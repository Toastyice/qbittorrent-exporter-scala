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
        .flatMap { raw =>
          Uri.fromString(raw).toOption.filter(uri => uri.scheme.isDefined && uri.authority.isDefined) match
            // The HTTP client treats any scheme but https as plain HTTP, so a typo would send the API key in clear.
            case Some(uri) if !uri.scheme.exists(Schemes.contains) =>
              ConfigValue.failed(ConfigError("The qBittorrent URL must start with http:// or https://"))
            case Some(uri) => ConfigValue.default(uri)
            case None      => ConfigValue.failed(ConfigError(s"Invalid qBittorrent base URL: '$raw'"))
        }

    val apiKey: ConfigValue[Effect, Secret[String]] =
      variable("QBITTORRENT_API_KEY").flatMap {
        case Some(key) => ConfigValue.default(Secret(key))
        case None      => ConfigValue.failed(ConfigError("QBITTORRENT_API_KEY must be set"))
      }

    (baseUrl, apiKey).parMapN(Config.apply)
