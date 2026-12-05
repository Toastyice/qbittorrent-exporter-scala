package qbittorrent.exporter

import org.http4s.Status

/** Why qBittorrent could not be read. Messages never contain anything from a response body, as those hold
  * private data such as tracker passkeys, and messages end up in logs and error responses.
  */
sealed abstract class ApiError(message: String, cause: Option[Throwable] = None)
    extends RuntimeException(message, cause.orNull)

object ApiError:

  final case class Rejected(endpoint: String, status: Status)
      extends ApiError(
        s"qBittorrent rejected the request to $endpoint (${status.code}). " +
          "Check QBITTORRENT_API_KEY; API keys require qBittorrent 5.2.0 or newer."
      )

  final case class UnexpectedStatus(endpoint: String, status: Status)
      extends ApiError(s"An error occurred calling $endpoint (${status.code})")

  /** The body was not JSON (no path), or not of the expected shape at `path`. Deliberately has no cause,
    * because the decoders' own errors quote the body.
    */
  final case class InvalidResponse(endpoint: String, path: Option[String])
      extends ApiError(
        path.fold(s"qBittorrent sent invalid JSON for $endpoint")(at =>
          s"qBittorrent sent an unexpected response for $endpoint at '$at'"
        )
      )

  final case class Transport(endpoint: String, underlying: Throwable)
      extends ApiError(s"Could not read $endpoint from the qBittorrent API", Some(underlying))
