package qbittorrent.exporter

import cats.effect.Concurrent
import cats.syntax.all.*
import ciris.Secret
import io.circe.Decoder
import org.http4s.circe.CirceEntityCodec.circeEntityDecoder
import org.http4s.client.Client
import org.http4s.headers.Authorization
import org.http4s.{AuthScheme, Credentials, EntityDecoder, Method, Request, Status, Uri}

trait QbtClient[F[_]]:
  def version: F[String]
  def torrents: F[List[Torrent]]
  def preferences: F[Preferences]
  def mainData: F[MainData]

final case class ApiError(message: String, cause: Option[Throwable] = None)
    extends RuntimeException(message, cause.orNull)

object QbtClient:

  /** A client authenticating every request with a qBittorrent API key (qBittorrent 5.2.0 or newer).
    *
    * There is no session: the `auth` endpoints are never called, and a rejected key is not retried.
    */
  def apply[F[_]: Concurrent](http: Client[F], baseUrl: Uri, apiKey: Secret[String]): QbtClient[F] =
    new QbtClient[F]:

      private def get[A](segments: String*)(using EntityDecoder[F, A]): F[A] =
        val uri      = segments.foldLeft(baseUrl / "api" / "v2")(_ / _)
        val endpoint = segments.mkString("/", "/", "")
        val request  = Request[F](Method.GET, uri).putHeaders(
          Authorization(Credentials.Token(AuthScheme.Bearer, apiKey.value))
        )

        http
          .run(request)
          .use { response =>
            response.status match
              case Status.Ok                                         => response.as[A]
              case status @ (Status.Unauthorized | Status.Forbidden) =>
                ApiError(
                  s"qBittorrent rejected the request to $endpoint (${status.code}). " +
                    "Check QBITTORRENT_API_KEY; API keys require qBittorrent 5.2.0 or newer."
                ).raiseError[F, A]
              case status =>
                ApiError(s"An error occurred calling $endpoint (${status.code})").raiseError[F, A]
          }
          .adaptError {
            case e if !e.isInstanceOf[ApiError] =>
              ApiError(s"Could not read $endpoint from the qBittorrent API: ${e.getMessage}", Some(e))
          }

      private def getJson[A: Decoder](segments: String*): F[A] =
        get[A](segments*)(using circeEntityDecoder[F, A])

      def version: F[String]          = get[String]("app", "version")(using EntityDecoder.text[F])
      def torrents: F[List[Torrent]]  = getJson[List[Torrent]]("torrents", "info")
      def preferences: F[Preferences] = getJson[Preferences]("app", "preferences")
      def mainData: F[MainData]       = getJson[MainData]("sync", "maindata")
