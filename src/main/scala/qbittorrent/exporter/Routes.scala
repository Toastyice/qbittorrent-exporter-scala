package qbittorrent.exporter

import cats.effect.Temporal
import cats.effect.implicits.*
import cats.effect.std.Supervisor
import cats.syntax.all.*
import org.http4s.dsl.Http4sDsl
import org.http4s.headers.`Content-Type`
import org.http4s.{HttpRoutes, MediaType, Request}
import org.typelevel.ci.*
import org.typelevel.log4cats.Logger

import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeoutException
import scala.concurrent.duration.*

object Routes:

  /** The longest a scrape of qBittorrent may run, however long callers are prepared to wait. */
  val ScrapeLimit: FiniteDuration = 60.seconds

  private val DefaultDeadline: FiniteDuration = 10.seconds

  private val Exposition: `Content-Type` =
    `Content-Type`(MediaType.text.plain.withExtensions(Map("version" -> "0.0.4")), org.http4s.Charset.`UTF-8`)

  /** Reads everything from qBittorrent concurrently and renders it. */
  def scrape[F[_]: Temporal](client: QbtClient[F]): F[Array[Byte]] =
    (client.version, client.preferences, client.mainData)
      .parMapN(Snapshot.apply)
      .map(snapshot => Prometheus.render(QbtMetrics.from(snapshot)).getBytes(StandardCharsets.UTF_8))

  /** How long to let a caller wait: half a second less than the timeout Prometheus announces (or half of a
    * timeout below a second), so that it still gets an answer.
    */
  def deadline[F[_]](request: Request[F]): FiniteDuration =
    request.headers
      .get(ci"X-Prometheus-Scrape-Timeout-Seconds")
      .flatMap(_.head.value.toDoubleOption)
      .filter(_ > 0)
      .fold(DefaultDeadline)(seconds => ((seconds - 0.5).max(seconds / 2).min(120) * 1000).toLong.millis)

  /** Concurrent requests share one scrape, so that slow or frequent callers cannot multiply the memory use
    * and the load on qBittorrent.
    */
  def apply[F[_]: Temporal: Logger](client: QbtClient[F], supervisor: Supervisor[F]): F[HttpRoutes[F]] =
    val dsl = Http4sDsl[F]
    import dsl.*

    // Logged here, once per scrape, rather than once for every caller waiting on it.
    val logged: F[Array[Byte]] =
      scrape(client).timed
        .flatTap((duration, _) => Logger[F].debug(s"Scrape completed in ${duration.toMillis}ms"))
        .map((_, body) => body)
        .onError {
          case e: ApiError.Transport => Logger[F].error(e)(e.getMessage)
          case e: ApiError           => Logger[F].error(e.getMessage)
          case e                     => Logger[F].error(e)("The scrape failed unexpectedly")
        }

    SingleFlight(supervisor, ScrapeLimit)(logged).map { shared =>
      HttpRoutes.of[F] { case request @ GET -> Root / "metrics" =>
        shared.timeout(deadline(request)).attempt.flatMap {
          case Right(body)               => Ok(body).map(_.withContentType(Exposition))
          case Left(_: TimeoutException) =>
            Logger[F].warn("Timed out waiting for qBittorrent") *>
              ServiceUnavailable("Timed out waiting for qBittorrent.")
          case Left(error: ApiError) => InternalServerError(s"An error occurred. ${error.getMessage}")
          case Left(_)               => InternalServerError("An error occurred. See the exporter logs.")
        }
      }
    }
