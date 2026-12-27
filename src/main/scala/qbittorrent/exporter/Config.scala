package qbittorrent.exporter

import cats.syntax.all.*
import ciris.*
import org.http4s.Uri

final case class Config(baseUrl: Uri, apiKey: Secret[String])

object Config:

  private val Schemes = Set(Uri.Scheme.http, Uri.Scheme.https)

  val value: ConfigValue[Effect, Config] = from(env(_))

  /** Builds the configuration from any variable lookup, so that tests do not depend on the process
    * environment.
    */
  def from(lookup: String => ConfigValue[Effect, String]): ConfigValue[Effect, Config] =
    // Blank variables count as unset.
    def variable(name: String): ConfigValue[Effect, Option[String]] =
      lookup(name).option.map(_.map(_.trim).filter(_.nonEmpty))

    def withDefault(name: String, fallback: String): ConfigValue[Effect, String] =
      variable(name).map(_.getOrElse(fallback))

    val fromParts: ConfigValue[Effect, String] =
      (
        withDefault("QBITTORRENT_PROTOCOL", "http"),
        withDefault("QBITTORRENT_HOST", "localhost"),
        withDefault("QBITTORRENT_PORT", "8080"),
      ).parMapN((protocol, host, port) => s"$protocol://$host:$port")

    val baseUrl: ConfigValue[Effect, Uri] =
      variable("QBITTORRENT_BASE_URL")
        .flatMap(_.fold(fromParts)(ConfigValue.loaded(ConfigKey.env("QBITTORRENT_BASE_URL"), _)))
        .flatMap(raw => parseUrl(raw).fold(e => ConfigValue.failed(ConfigError(e)), ConfigValue.default(_)))

    val apiKey: ConfigValue[Effect, Secret[String]] =
      variable("QBITTORRENT_API_KEY").flatMap {
        case Some(key) => ConfigValue.default(Secret(key))
        case None      => ConfigValue.failed(ConfigError("QBITTORRENT_API_KEY must be set"))
      }

    (baseUrl, apiKey).parMapN(Config.apply)

  /** Checks the URL up front. Errors do not repeat it, as it may hold a password. */
  private def parseUrl(raw: String): Either[String, Uri] =
    Uri.fromString(raw).toOption.filter(uri => uri.scheme.isDefined && uri.authority.isDefined) match
      case None => Left("The qBittorrent URL is invalid; it should look like http://localhost:8080")
      // The HTTP client treats any scheme but https as plain HTTP, so a typo would send the API key in clear.
      case Some(uri) if !uri.scheme.exists(Schemes.contains) =>
        Left("The qBittorrent URL must start with http:// or https://")
      // It would never be sent, only logged.
      case Some(uri) if uri.userInfo.isDefined =>
        Left("The qBittorrent URL must not contain a username or password")
      case Some(uri) if uri.port.exists(port => port < 1 || port > 65535) =>
        Left("The qBittorrent port must be between 1 and 65535")
      case Some(uri) => Right(uri)
