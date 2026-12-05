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
