package qbittorrent.exporter

import qbittorrent.exporter.Prometheus.{Gauge, Sample}

/** Everything read from qBittorrent for a single scrape. */
final case class Snapshot(
    version: String,
    torrents: List[Torrent],
    preferences: Preferences,
    mainData: MainData,
)

/** Maps a [[Snapshot]] to gauges. Metric names, labels and help texts match the original Java exporter, so
  * that existing dashboards keep working.
  */
object QbtMetrics:

  private val Prefix = "qbittorrent_"

  def from(snapshot: Snapshot): List[Gauge] =
    val Snapshot(version, torrents, preferences, MainData(state)) = snapshot

    def labelled(name: String, help: String, samples: List[Sample]): Gauge =
      Gauge(Prefix + name, help, samples)

    def gauge(name: String, help: String, value: Double): Gauge =
      labelled(name, help, List(Sample(value)))

    def perTorrent(name: String, help: String)(value: Torrent => Double): Gauge =
      labelled(name, help, torrents.map(t => Sample(value(t), List("name" -> t.name))))

    val states =
      torrents.groupBy(_.state).toList.sortBy(_._1).map { (name, matching) =>
        Sample(matching.size.toDouble, List("name" -> name))
      }

    List(
      labelled("app_version", "The current qBittorrent version", List(Sample(1, List("version" -> version)))),
      perTorrent("torrent_download_speed_bytes", "The current download speed of torrents (in bytes)")(
        _.dlSpeed.toDouble
      ),
      perTorrent("torrent_upload_speed_bytes", "The current upload speed of torrents (in bytes)")(
        _.upSpeed.toDouble
      ),
      perTorrent("torrent_eta", "The current ETA for each torrent (in seconds)")(_.eta.toDouble),
      perTorrent("torrent_progress", "The current progress of torrents")(_.progress),
      perTorrent("torrent_time_active", "The total active time (in seconds)")(_.timeActive.toDouble),
      labelled("torrent_states", "The current state of torrents", states),
      perTorrent("torrent_seeders", "The current number of seeders for each torrent")(_.numSeeds.toDouble),
      perTorrent("torrent_leechers", "The current number of leechers for each torrent")(_.numLeechs.toDouble),
      perTorrent("torrent_ratio", "The current ratio each torrent")(_.ratio),
      perTorrent("torrent_amount_left_bytes", "The amount remaining for each torrent (in bytes)")(
        _.amountLeft.toDouble
      ),
      perTorrent("torrent_size_bytes", "The size for each torrent (in bytes)")(_.size.toDouble),
      labelled("torrent_info", "All info for torrents", torrents.map(info)),
      perTorrent(
        "torrent_session_downloaded_bytes",
        "The current session download amount of torrents (in bytes)",
      )(_.downloadedSession.toDouble),
      perTorrent(
        "torrent_session_uploaded_bytes",
        "The current session upload amount of torrents (in bytes)",
      )(_.uploadedSession.toDouble),
      perTorrent(
        "torrent_total_downloaded_bytes",
        "The current total download amount of torrents (in bytes)",
      )(_.downloaded.toDouble),
      perTorrent("torrent_total_uploaded_bytes", "The current total upload amount of torrents (in bytes)")(
        _.uploaded.toDouble
      ),
      gauge(
        "app_max_active_downloads",
        "The max number of downloads allowed",
        preferences.maxActiveDownloads.toDouble,
      ),
      gauge(
        "app_max_active_uploads",
        "The max number of active uploads allowed",
        preferences.maxActiveUploads.toDouble,
      ),
      gauge(
        "app_max_active_torrents",
        "The max number of active torrents allowed",
        preferences.maxActiveTorrents.toDouble,
      ),
      gauge(
        "app_download_rate_limit_bytes",
        "The global download rate limit (in bytes)",
        state.dlRateLimit.toDouble,
      ),
      gauge(
        "app_upload_rate_limit_bytes",
        "The global upload rate limit (in bytes)",
        state.upRateLimit.toDouble,
      ),
      gauge(
        "app_alt_download_rate_limit_bytes",
        "The alternate download rate limit (in bytes)",
        preferences.altDlLimit.toDouble,
      ),
      gauge(
        "app_alt_upload_rate_limit_bytes",
        "The alternate upload rate limit (in bytes)",
        preferences.altUpLimit.toDouble,
      ),
      gauge(
        "app_alt_rate_limits_enabled",
        "If alternate rate limits are enabled",
        if state.useAltSpeedLimits then 1 else 0,
      ),
      gauge(
        "global_alltime_downloaded_bytes",
        "The all-time total download amount of torrents (in bytes)",
        state.alltimeDl.toDouble,
      ),
      gauge(
        "global_alltime_uploaded_bytes",
        "The all-time total upload amount of torrents (in bytes)",
        state.alltimeUl.toDouble,
      ),
      gauge(
        "global_session_downloaded_bytes",
        "The total download amount of torrents for this session (in bytes)",
        state.dlInfoData.toDouble,
      ),
      gauge(
        "global_session_uploaded_bytes",
        "The total upload amount of torrents for this session (in bytes)",
        state.upInfoData.toDouble,
      ),
      gauge(
        "global_download_speed_bytes",
        "The current download speed of all torrents (in bytes)",
        state.dlInfoSpeed.toDouble,
      ),
      gauge(
        "global_upload_speed_bytes",
        "The total current upload speed of all torrents (in bytes)",
        state.upInfoSpeed.toDouble,
      ),
      gauge("global_ratio", "The current global ratio of all torrents", state.globalRatio),
      gauge("global_torrents", "The total number of torrents", torrents.size.toDouble),
    )

  private def info(t: Torrent): Sample =
    Sample(
      1,
      List(
        "name"               -> t.name,
        "state"              -> t.state,
        "size"               -> t.size.toString,
        "progress"           -> t.progress.toString,
        "seeders"            -> t.numSeeds.toString,
        "leechers"           -> t.numLeechs.toString,
        "dl_speed"           -> t.dlSpeed.toString,
        "up_speed"           -> t.upSpeed.toString,
        "amount_left"        -> t.amountLeft.toString,
        "time_active"        -> t.timeActive.toString,
        "eta"                -> t.eta.toString,
        "uploaded"           -> t.uploaded.toString,
        "uploaded_session"   -> t.uploadedSession.toString,
        "downloaded"         -> t.downloaded.toString,
        "downloaded_session" -> t.downloadedSession.toString,
        "max_ratio"          -> t.maxRatio.toString,
        "ratio"              -> t.ratio.toString,
      ),
    )
