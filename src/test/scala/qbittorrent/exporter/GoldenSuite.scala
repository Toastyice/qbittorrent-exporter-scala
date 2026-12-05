package qbittorrent.exporter

import cats.effect.IO
import fs2.io.readClassLoaderResource
import fs2.text
import weaver.SimpleIOSuite

/** Pins the whole exposition output: metric names, help texts, labels, order and number formats. */
object GoldenSuite extends SimpleIOSuite:

  private def torrent(name: String, seed: Long, ratio: Double): Torrent =
    Torrent(
      name = name,
      state = if seed % 2 == 0 then "uploading" else "stalledDL",
      size = seed * 1000,
      progress = 0.5,
      numSeeds = seed + 1,
      numLeechs = seed + 2,
      dlSpeed = seed + 3,
      upSpeed = seed + 4,
      amountLeft = seed + 5,
      timeActive = seed + 6,
      eta = 8640000,
      uploaded = seed + 7,
      uploadedSession = seed + 8,
      downloaded = seed + 9,
      downloadedSession = seed + 10,
      maxRatio = -1,
      ratio = ratio,
    )

  // The first and last torrent share a name, and one name needs escaping.
  private[exporter] val snapshot = Snapshot(
    "v5.3.1",
    Preferences(101, 102, 103, 104, 105),
    MainData(
      ServerState(201, 202, 203, 204, 205, 206, 1.25, 207, 208, useAltSpeedLimits = true),
      List(
        torrent("same", 1, 0.1),
        torrent("a\\b\"c\nd", 2, Double.PositiveInfinity),
        torrent("same", 3, 1.0e10),
      ),
    ),
  )

  test("the exposition output matches the golden file") {
    readClassLoaderResource[IO]("metrics.golden")
      .through(text.utf8.decode)
      .compile
      .string
      .map(golden => expect.same(Prometheus.render(QbtMetrics.from(snapshot)), golden))
  }
