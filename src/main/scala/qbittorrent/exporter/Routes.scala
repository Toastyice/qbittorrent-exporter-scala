package qbittorrent.exporter

import cats.effect.Temporal
import cats.effect.implicits.*
import cats.syntax.all.*
import org.http4s.dsl.Http4sDsl
import org.http4s.headers.`Content-Type`
import org.http4s.{HttpRoutes, MediaType}
import org.typelevel.log4cats.Logger

object Routes:

  private val Exposition: `Content-Type` =
    `Content-Type`(MediaType.text.plain.withExtensions(Map("version" -> "0.0.4")), org.http4s.Charset.`UTF-8`)

  /** Reads everything from qBittorrent concurrently. Each scrape is independent: no state is shared. */
  def scrape[F[_]: Temporal](client: QbtClient[F]): F[String] =
    (client.version, client.torrents, client.preferences, client.mainData)
      .parMapN(Snapshot.apply)
      .map(snapshot => Prometheus.render(QbtMetrics.from(snapshot)))

  def apply[F[_]: Temporal: Logger](client: QbtClient[F]): HttpRoutes[F] =
    val dsl = Http4sDsl[F]
    import dsl.*

    HttpRoutes.of[F] { case GET -> Root / "metrics" =>
      scrape(client).timed.attempt.flatMap {
        case Right((duration, body)) =>
          Logger[F].debug(s"Scrape completed in ${duration.toMillis}ms") *>
            Ok(body).map(_.withContentType(Exposition))
        case Left(error) =>
          Logger[F].error(error)("An error occurred calling the qBittorrent API") *>
            InternalServerError(s"An error occurred. ${error.getMessage}")
      }
    }
