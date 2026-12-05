package qbittorrent.exporter

import cats.effect.{IO, Ref}
import cats.syntax.all.*
import ciris.Secret
import org.http4s.*
import org.http4s.client.Client
import org.http4s.implicits.*
import org.typelevel.ci.*
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.noop.NoOpLogger
import weaver.SimpleIOSuite

object ExporterSuite extends SimpleIOSuite:

  private given Logger[IO] = NoOpLogger[IO]

  private val torrents =
    """[{"name":"one","state":"uploading","size":10},{"name":"two","state":"uploading","size":20}]"""

  private def body(path: String): String =
    if path.endsWith("/app/version") then "v5.3.1"
    else if path.endsWith("/torrents/info") then torrents
    else if path.endsWith("/app/preferences") then """{"max_active_downloads":3}"""
    else """{"server_state":{"global_ratio":"-","use_alt_speed_limits":true}}"""

  private def fake(seen: Ref[IO, List[Request[IO]]], status: Status = Status.Ok): Client[IO] =
    Client.fromHttpApp(HttpApp[IO] { request =>
      seen.update(request :: _).as(Response[IO](status).withEntity(body(request.uri.path.renderString)))
    })

  private def exporter(http: Client[IO], base: Uri = uri"http://qbt:8080"): Client[IO] =
    Client.fromHttpApp(Routes[IO](QbtClient[IO](http, base, Secret("qbt_key"))).orNotFound)

  test("authenticates every request with the API key and never logs in") {
    for
      seen     <- Ref[IO].of(List.empty[Request[IO]])
      metrics  <- exporter(fake(seen)).expect[String](uri"/metrics")
      requests <- seen.get
    yield
      val paths = expect.same(
        requests.map(_.uri.path.renderString).sorted,
        List(
          "/api/v2/app/preferences",
          "/api/v2/app/version",
          "/api/v2/sync/maindata",
          "/api/v2/torrents/info",
        ),
      )
      val headers = forEach(requests) { request =>
        expect.same(request.headers.get(ci"Authorization").map(_.head.value), Some("Bearer qbt_key")) and
          expect(request.headers.get(ci"Cookie").isEmpty)
      }
      val lines = forEach(
        List(
          """qbittorrent_app_version{version="v5.3.1"} 1.0""",
          """qbittorrent_torrent_size_bytes{name="two"} 20.0""",
          """qbittorrent_torrent_states{name="uploading"} 2.0""",
          "qbittorrent_app_max_active_downloads 3.0",
          "qbittorrent_app_alt_rate_limits_enabled 1.0",
          "qbittorrent_global_torrents 2.0",
        )
      )(line => expect(metrics.linesIterator.contains(clue(line))))

      paths and headers and lines
  }

  test("keeps a base URL path prefix, with or without a trailing slash") {
    List(uri"http://host/qbt", uri"http://host/qbt/")
      .traverse { base =>
        for
          seen     <- Ref[IO].of(List.empty[Request[IO]])
          _        <- exporter(fake(seen), base).expect[String](uri"/metrics")
          requests <- seen.get
        yield requests.map(_.uri.path.renderString)
      }
      .map(paths => forEach(paths.flatten)(path => expect(clue(path).startsWith("/qbt/api/v2/"))))
  }

  List(Status.Unauthorized, Status.Forbidden).foreach { status =>
    test(s"a rejected key (${status.code}) yields a 500 without retries or leaking the key") {
      for
        seen   <- Ref[IO].of(List.empty[Request[IO]])
        result <- exporter(fake(seen, status))
          .run(Request[IO](uri = uri"/metrics"))
          .use(response => response.as[String].map(response.status -> _))
        requests <- seen.get
      yield
        val (answered, message) = result
        expect.same(answered, Status.InternalServerError) and
          expect(clue(message).contains("QBITTORRENT_API_KEY")) and
          expect(!message.contains("qbt_key")) and
          expect.same(requests.map(_.uri).distinct.size, requests.size)
    }
  }
