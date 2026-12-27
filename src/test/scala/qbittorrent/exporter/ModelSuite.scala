package qbittorrent.exporter

import io.circe.parser.decode
import weaver.FunSuite

object ModelSuite extends FunSuite:

  test("missing, null and out of range numbers decode to zero") {
    val torrent = decode[Torrent]("""{"name":"a","size":99999999999999999999,"eta":null,"ratio":1.5}""")
    matches(torrent) { case Right(t) =>
      expect.same((t.size, t.eta, t.uploaded, t.ratio), (0L, 0L, 0L, 1.5))
    }
  }

  // Lenient decoding turns a misspelt field name into a silent zero, so the tests below give every field a value of
  // its own. The fields that are not read are there because their names are easily confused with those that are.

  test("every maindata field is read from its qBittorrent name") {
    val response = """{
      "rid": 1,
      "full_update": true,
      "server_state": {
        "alltime_dl": 201, "alltime_ul": 202, "dl_info_data": 203, "up_info_data": 204, "dl_info_speed": 205,
        "up_info_speed": 206, "global_ratio": "1.25", "dl_rate_limit": 207, "up_rate_limit": 208,
        "use_alt_speed_limits": true, "total_wasted_session": 901, "total_peer_connections": 902
      },
      "torrents": {
        "aa": {
          "name": "one", "state": "stalledDL", "size": 301, "progress": 0.5, "num_seeds": 302, "num_leechs": 303,
          "dlspeed": 304, "upspeed": 305, "amount_left": 306, "time_active": 307, "eta": 308, "uploaded": 309,
          "uploaded_session": 310, "downloaded": 311, "downloaded_session": 312, "max_ratio": 2.5, "ratio": 0.75,
          "total_size": 903, "completed": 904, "num_complete": 905, "num_incomplete": 906, "dl_limit": 907,
          "up_limit": 908, "ratio_limit": -2, "seeding_time": 909
        }
      }
    }"""
    val expected = MainData(
      ServerState(
        alltimeDl = 201,
        alltimeUl = 202,
        dlInfoData = 203,
        upInfoData = 204,
        dlInfoSpeed = 205,
        upInfoSpeed = 206,
        globalRatio = 1.25,
        dlRateLimit = 207,
        upRateLimit = 208,
        useAltSpeedLimits = true,
      ),
      List(
        Torrent(
          name = "one",
          state = "stalledDL",
          size = 301,
          progress = 0.5,
          numSeeds = 302,
          numLeechs = 303,
          dlSpeed = 304,
          upSpeed = 305,
          amountLeft = 306,
          timeActive = 307,
          eta = 308,
          uploaded = 309,
          uploadedSession = 310,
          downloaded = 311,
          downloadedSession = 312,
          maxRatio = 2.5,
          ratio = 0.75,
        )
      ),
    )
    expect.same(decode[MainData](response).toOption, Some(expected))
  }

  test("every preferences field is read from its qBittorrent name") {
    val response = """{
      "alt_dl_limit": 101, "alt_up_limit": 102, "max_active_downloads": 103, "max_active_uploads": 104,
      "max_active_torrents": 105, "dl_limit": 901, "up_limit": 902, "max_uploads": 903
    }"""
    val expected = Preferences(
      altDlLimit = 101,
      altUpLimit = 102,
      maxActiveDownloads = 103,
      maxActiveUploads = 104,
      maxActiveTorrents = 105,
    )
    expect.same(decode[Preferences](response).toOption, Some(expected))
  }

  test("global_ratio is read from a string, with '-' meaning zero") {
    def ratio(raw: String) =
      decode[MainData](s"""{"server_state":{"global_ratio":"$raw"}}""").toOption
        .map(_.serverState.globalRatio)

    expect.same(ratio("1.25"), Some(1.25)) and expect.same(ratio("-"), Some(0d))
  }

  test("torrents are read from maindata in hash order, and may be absent") {
    def names(torrents: String) =
      decode[MainData](s"""{"server_state":{}$torrents}""").toOption.map(_.torrents.map(_.name))

    expect.same(names(""","torrents":{"b":{"name":"2"},"a":{"name":"1"}}"""), Some(List("1", "2"))) and
      expect.same(names(""), Some(Nil))
  }

  test("responses of an unexpected shape are rejected") {
    expect(decode[Preferences]("[]").isLeft) and expect(decode[MainData]("{}").isLeft)
  }
