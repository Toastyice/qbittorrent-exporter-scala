package qbittorrent.exporter

import cats.effect.Concurrent
import cats.syntax.all.*
import ciris.Secret
import io.circe.{CursorOp, Decoder, Json}
import org.http4s.circe.jsonDecoder
import org.http4s.client.Client
import org.http4s.headers.Authorization
import org.http4s.{
  AuthScheme,
  Credentials,
  DecodeFailure,
  EntityDecoder,
  Method,
  Request,
  Response,
  Status,
  Uri,
}

trait QbtClient[F[_]]:
  def version: F[String]
  def preferences: F[Preferences]
  def mainData: F[MainData]

object QbtClient:

  /** A client authenticating every request with a qBittorrent API key (qBittorrent 5.2.0 or newer).
    *
    * There is no session: the `auth` endpoints are never called, and a rejected key is not retried.
    */
  def apply[F[_]: Concurrent](http: Client[F], baseUrl: Uri, apiKey: Secret[String]): QbtClient[F] =
    new QbtClient[F]:

      private def get[A](endpoint: String, uri: Uri)(read: Response[F] => F[A]): F[A] =
        val request = Request[F](Method.GET, uri).putHeaders(
          Authorization(Credentials.Token(AuthScheme.Bearer, apiKey.value))
        )

        http
          .run(request)
          .use { response =>
            response.status match
              case Status.Ok                                         => read(response)
              case status @ (Status.Unauthorized | Status.Forbidden) =>
                ApiError.Rejected(endpoint, status).raiseError[F, A]
              case status => ApiError.UnexpectedStatus(endpoint, status).raiseError[F, A]
          }
          .adaptError {
            case e if !e.isInstanceOf[ApiError] => ApiError.Transport(endpoint, e)
          }

      // Parsing and decoding are separate steps so that neither failure can carry the body along.
      private def getJson[A: Decoder](first: String, second: String): F[A] =
        val endpoint = s"/$first/$second"
        get(endpoint, api / first / second) { response =>
          response
            .as[Json](using summon, jsonDecoder[F])
            .adaptError { case _: DecodeFailure => ApiError.InvalidResponse(endpoint, None) }
            .flatMap { json =>
              json
                .as[A]
                .leftMap(failure =>
                  ApiError.InvalidResponse(endpoint, Some(CursorOp.opsToPath(failure.history.map(redact))))
                )
                .liftTo[F]
            }
        }

      // Keys below these two come from the response, and so must not end up in an error message.
      private def redact(op: CursorOp): CursorOp = op match
        case CursorOp.DownField(key) if key != "server_state" && key != "torrents" => CursorOp.DownField("*")
        case other                                                                 => other

      private def api: Uri = baseUrl / "api" / "v2"

      def version: F[String] =
        get("/app/version", api / "app" / "version")(_.as[String](using summon, EntityDecoder.text[F]))

      def preferences: F[Preferences] = getJson[Preferences]("app", "preferences")
      def mainData: F[MainData]       = getJson[MainData]("sync", "maindata")
