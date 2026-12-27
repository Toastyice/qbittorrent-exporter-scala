package qbittorrent.exporter

import io.circe.{Decoder, DecodingFailure, HCursor, Json}

/** The subset of the qBittorrent WebAPI responses that is turned into metrics.
  *
  * Decoding is deliberately lenient about individual fields: a missing, null or out of range value becomes
  * zero (or empty) so that one odd torrent does not fail the whole scrape. Anything other than an object
  * where one is expected does fail it.
  */
final case class Torrent(
    name: String,
    state: String,
    size: Long,
    progress: Double,
    numSeeds: Long,
    numLeechs: Long,
    dlSpeed: Long,
    upSpeed: Long,
    amountLeft: Long,
    timeActive: Long,
    eta: Long,
    uploaded: Long,
    uploadedSession: Long,
    downloaded: Long,
    downloadedSession: Long,
    maxRatio: Double,
    ratio: Double,
)

final case class ServerState(
    alltimeDl: Long,
    alltimeUl: Long,
    dlInfoData: Long,
    upInfoData: Long,
    dlInfoSpeed: Long,
    upInfoSpeed: Long,
    globalRatio: Double,
    dlRateLimit: Long,
    upRateLimit: Long,
    useAltSpeedLimits: Boolean,
)

final case class MainData(serverState: ServerState, torrents: List[Torrent])

final case class Preferences(
    altDlLimit: Long,
    altUpLimit: Long,
    maxActiveDownloads: Long,
    maxActiveUploads: Long,
    maxActiveTorrents: Long,
)

object Lenient:

  private def field[A](c: HCursor, key: String, fallback: A)(read: Json => Option[A]): A =
    c.downField(key).focus.flatMap(read).getOrElse(fallback)

  def long(c: HCursor, key: String): Long =
    field(c, key, 0L)(json => json.asNumber.flatMap(_.toLong).orElse(json.asString.flatMap(_.toLongOption)))

  def double(c: HCursor, key: String): Double =
    field(c, key, 0d)(json => json.asNumber.map(_.toDouble).orElse(json.asString.flatMap(_.toDoubleOption)))

  def string(c: HCursor, key: String): String = field(c, key, "")(_.asString)

  def boolean(c: HCursor, key: String): Boolean = field(c, key, false)(_.asBoolean)

  def obj[A](read: HCursor => A): Decoder[A] = Decoder.instance { c =>
    Either.cond(c.value.isObject, read(c), DecodingFailure("Expected a JSON object", c.history))
  }

object Torrent:
  given Decoder[Torrent] = Lenient.obj { c =>
    import Lenient.*
    Torrent(
      name = string(c, "name"),
      state = string(c, "state"),
      size = long(c, "size"),
      progress = double(c, "progress"),
      numSeeds = long(c, "num_seeds"),
      numLeechs = long(c, "num_leechs"),
      dlSpeed = long(c, "dlspeed"),
      upSpeed = long(c, "upspeed"),
      amountLeft = long(c, "amount_left"),
      timeActive = long(c, "time_active"),
      eta = long(c, "eta"),
      uploaded = long(c, "uploaded"),
      uploadedSession = long(c, "uploaded_session"),
      downloaded = long(c, "downloaded"),
      downloadedSession = long(c, "downloaded_session"),
      maxRatio = double(c, "max_ratio"),
      ratio = double(c, "ratio"),
    )
  }

object ServerState:
  given Decoder[ServerState] = Lenient.obj { c =>
    import Lenient.*
    ServerState(
      alltimeDl = long(c, "alltime_dl"),
      alltimeUl = long(c, "alltime_ul"),
      dlInfoData = long(c, "dl_info_data"),
      upInfoData = long(c, "up_info_data"),
      dlInfoSpeed = long(c, "dl_info_speed"),
      upInfoSpeed = long(c, "up_info_speed"),
      // qBittorrent sends this as a string, and as "-" while there is no transfer history.
      globalRatio = double(c, "global_ratio"),
      dlRateLimit = long(c, "dl_rate_limit"),
      upRateLimit = long(c, "up_rate_limit"),
      useAltSpeedLimits = boolean(c, "use_alt_speed_limits"),
    )
  }

object MainData:
  given Decoder[MainData] = Decoder.instance { c =>
    for
      serverState <- c.downField("server_state").as[ServerState]
      // Keyed by info hash, and left out when there are no torrents. Sorting by hash keeps the order, and so the
      // winner among torrents sharing a name, stable between scrapes.
      torrents <- c.downField("torrents").as[Option[Map[String, Torrent]]]
    yield MainData(serverState, torrents.fold(Nil)(_.toList.sortBy(_._1).map(_._2)))
  }

object Preferences:
  given Decoder[Preferences] = Lenient.obj { c =>
    import Lenient.*
    Preferences(
      altDlLimit = long(c, "alt_dl_limit"),
      altUpLimit = long(c, "alt_up_limit"),
      maxActiveDownloads = long(c, "max_active_downloads"),
      maxActiveUploads = long(c, "max_active_uploads"),
      maxActiveTorrents = long(c, "max_active_torrents"),
    )
  }
