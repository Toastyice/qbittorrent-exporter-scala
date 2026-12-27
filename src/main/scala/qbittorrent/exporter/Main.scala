package qbittorrent.exporter

import cats.effect.std.Supervisor
import cats.effect.{IO, IOApp, Resource}
import com.comcast.ip4s.*
import org.http4s.Uri
import org.http4s.ember.client.EmberClientBuilder
import org.http4s.ember.server.EmberServerBuilder
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.slf4j.Slf4jLogger

import java.util.concurrent.TimeoutException
import scala.concurrent.duration.*

object Main extends IOApp.Simple:

  private val MetricsHost = ipv4"0.0.0.0"
  private val MetricsPort = port"17871"

  private val ConnectionCheckLimit = 10.seconds

  def run: IO[Unit] =
    Slf4jLogger.create[IO].flatMap { logger =>
      given Logger[IO] = logger
      app.useForever
    }

  private def app(using logger: Logger[IO]): Resource[IO, Unit] =
    for
      config <- Config.value.resource[IO]
      http   <- EmberClientBuilder.default[IO].withTimeout(30.seconds).build
      client = QbtClient[IO](http, config.baseUrl, config.apiKey)
      supervisor <- Supervisor[IO](await = false)
      routes     <- Resource.eval(Routes[IO](client, supervisor))
      _          <- EmberServerBuilder
        .default[IO]
        .withHost(MetricsHost)
        .withPort(MetricsPort)
        .withHttpApp(routes.orNotFound)
        .withShutdownTimeout(5.seconds)
        .build
      _ <- Resource.eval(logger.info(s"Serving metrics at http://$MetricsHost:$MetricsPort/metrics"))
      _ <- Resource.eval(checkConnection(client, config.baseUrl))
    yield ()

  // Only informative: qBittorrent may well come up after the exporter does.
  private[exporter] def checkConnection(client: QbtClient[IO], baseUrl: Uri)(using
      logger: Logger[IO]
  ): IO[Unit] =
    logger.info(s"Using qBittorrent url $baseUrl") *>
      client.version.timeout(ConnectionCheckLimit).attempt.flatMap {
        case Right(version)            => logger.info(s"Connected to qBittorrent $version")
        case Left(_: TimeoutException) =>
          logger.warn(s"qBittorrent did not answer within $ConnectionCheckLimit")
        case Left(error: ApiError.Transport) => logger.warn(error)(error.getMessage)
        case Left(error)                     => logger.warn(error.getMessage)
      }
