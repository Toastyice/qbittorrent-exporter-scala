package qbittorrent.exporter

import cats.effect.std.Supervisor
import cats.effect.testkit.TestControl
import cats.effect.{IO, Ref, Resource}
import cats.syntax.all.*
import ciris.Secret
import org.http4s.*
import org.http4s.client.Client
import org.http4s.headers.`Content-Type`
import org.http4s.implicits.*
import org.typelevel.ci.*
import org.typelevel.log4cats.Logger
import org.typelevel.log4cats.noop.NoOpLogger
import org.typelevel.log4cats.testing.StructuredTestingLogger
import weaver.SimpleIOSuite

import scala.concurrent.duration.*

object ExporterSuite extends SimpleIOSuite:

  private given Logger[IO] = NoOpLogger[IO]

  private val mainData =
    """{
      "server_state": {"global_ratio": "-", "use_alt_speed_limits": true},
      "torrents": {
        "bb": {"name": "two", "state": "uploading", "size": 20},
        "aa": {"name": "one", "state": "uploading", "size": 10}
      }
    }"""

  private def body(path: String): String =
    if path.endsWith("/app/version") then "v5.3.1"
    else if path.endsWith("/app/preferences") then """{"max_active_downloads":3}"""
    else mainData

  private def fake(seen: Ref[IO, List[Request[IO]]], status: String => Status = _ => Status.Ok): Client[IO] =
    Client.fromHttpApp(HttpApp[IO] { request =>
      val path = request.uri.path.renderString
      val kind = if path.endsWith("/app/version") then MediaType.text.plain else MediaType.application.json
      seen
        .update(request :: _)
        .as(Response[IO](status(path)).withEntity(body(path)).withContentType(`Content-Type`(kind)))
    })

  private def exporter(http: Client[IO], base: Uri = uri"http://qbt:8080"): Resource[IO, Client[IO]] =
    Supervisor[IO](await = false).evalMap { supervisor =>
      Routes[IO](QbtClient[IO](http, base, Secret("qbt_key")), supervisor)
        .map(routes => Client.fromHttpApp(routes.orNotFound))
    }

  test("authenticates every request with the API key and never logs in") {
    for
      seen     <- Ref[IO].of(List.empty[Request[IO]])
      metrics  <- exporter(fake(seen)).use(_.expect[String](uri"/metrics"))
      requests <- seen.get
    yield
      val paths = expect.same(
        requests.map(_.uri.path.renderString).sorted,
        List("/api/v2/app/preferences", "/api/v2/app/version", "/api/v2/sync/maindata"),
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
          _        <- exporter(fake(seen), base).use(_.expect[String](uri"/metrics"))
          requests <- seen.get
        yield requests.map(_.uri.path.renderString)
      }
      .map(paths => forEach(paths.flatten)(path => expect(clue(path).startsWith("/qbt/api/v2/"))))
  }

  List(Status.Unauthorized, Status.Forbidden).foreach { status =>
    test(s"a rejected key (${status.code}) yields a 500 that explains itself without leaking the key") {
      for
        seen   <- Ref[IO].of(List.empty[Request[IO]])
        result <- exporter(fake(seen, _ => status)).use(get(_))
      yield
        val (answered, message) = result
        expect.same(answered, Status.InternalServerError) and
          expect(clue(message).contains("QBITTORRENT_API_KEY")) and
          expect(!message.contains("qbt_key"))
    }
  }

  List(Status.Accepted, Status.InternalServerError).foreach { status =>
    test(s"a response with status ${status.code} fails the scrape, whatever its body") {
      for
        seen   <- Ref[IO].of(List.empty[Request[IO]])
        result <- exporter(fake(seen, _ => status)).use(get(_))
      yield expect.same(result._1, Status.InternalServerError) and
        expect(clue(result._2).contains(s"(${status.code})"))
    }
  }

  test("a connection failure yields a 500, with the cause only in the logs") {
    val http =
      Client[IO](_ => Resource.eval(IO.raiseError(java.io.IOException("connection refused by 10.0.0.1"))))
    val logger = StructuredTestingLogger.impl[IO]()
    val routes = Supervisor[IO](await = false).evalMap { supervisor =>
      Routes[IO](QbtClient[IO](http, uri"http://qbt", Secret("qbt_key")), supervisor)(using summon, logger)
    }
    for
      result  <- routes.use(r => get(Client.fromHttpApp(r.orNotFound)))
      entries <- logger.logged
    yield expect.same(result._1, Status.InternalServerError) and
      expect(clue(result._2).contains("Could not read")) and
      expect(!result._2.contains("10.0.0.1")) and
      expect(entries.flatMap(_.throwOpt).map(stackTrace).exists(_.contains("10.0.0.1")))
  }

  pureTest("the deadline stays below the announced timeout, within limits") {
    def deadline(announced: String) =
      Routes.deadline(
        Request[IO]().putHeaders(Header.Raw(ci"X-Prometheus-Scrape-Timeout-Seconds", announced))
      )
    expect.same(Routes.deadline(Request[IO]()), 10.seconds) and
      expect.same(deadline("0.5"), 250.millis) and
      expect.same(deadline("1"), 500.millis) and
      expect.same(deadline("15"), 14500.millis) and
      expect.same(deadline("1000"), 120.seconds) and
      expect.same(deadline("Infinity"), 120.seconds) and
      forEach(List("0", "-5", "NaN", "soon"))(invalid => expect.same(deadline(invalid), 10.seconds))
  }

  test("serves the Prometheus text content type") {
    Ref[IO].of(List.empty[Request[IO]]).flatMap { seen =>
      exporter(fake(seen)).use(_.run(Request[IO](uri = uri"/metrics")).use { response =>
        IO.pure(
          expect(clue(response.headers.get(ci"Content-Type").map(_.head.value)).exists(_.contains("0.0.4")))
        )
      })
    }
  }

  private def get(client: Client[IO], request: Request[IO] = Request[IO](uri = uri"/metrics")) =
    client.run(request).use(response => response.as[String].map(response.status -> _))

  private val Secrets = "passkey=SECRETPASSKEY"

  List(
    "of an unexpected shape"         -> s"""{"torrents":{"aa":{"tracker":"https://t.example/?$Secrets"}}}""",
    "with a field of the wrong type" -> s"""{"server_state":{},"torrents":["https://t.example/?$Secrets"]}""",
    "with an odd torrent key"        -> s"""{"server_state":{},"torrents":{"$Secrets":"x"}}""",
    "that is not JSON"               -> s"""{"server_state": https://t.example/?$Secrets""",
  ).foreach { (description, broken) =>
    test(s"a response $description is not copied into the error response or the logs") {
      val http = Client.fromHttpApp(HttpApp[IO] { request =>
        val path = request.uri.path.renderString
        IO.pure(
          if path.endsWith("/sync/maindata") then
            Response[IO]().withEntity(broken).withContentType(`Content-Type`(MediaType.application.json))
          else if path.endsWith("/app/preferences") then
            Response[IO]().withEntity("{}").withContentType(`Content-Type`(MediaType.application.json))
          else Response[IO]().withEntity("v5.3.1")
        )
      })
      val logger = StructuredTestingLogger.impl[IO]()
      val routes = Supervisor[IO](await = false).evalMap { supervisor =>
        Routes[IO](QbtClient[IO](http, uri"http://qbt", Secret("qbt_key")), supervisor)(using summon, logger)
      }
      for
        result  <- routes.use(r => get(Client.fromHttpApp(r.orNotFound)))
        entries <- logger.logged
      yield
        val (status, body) = result
        val logs           = entries.map(e => e.message + e.throwOpt.fold("")(stackTrace)).mkString("\n")
        expect.same(status, Status.InternalServerError) and
          expect(clue(body).contains("/sync/maindata")) and
          expect(!body.contains("SECRETPASSKEY")) and
          expect(clue(logs).contains("/sync/maindata")) and
          expect(!logs.contains("SECRETPASSKEY"))
    }
  }

  private def stackTrace(error: Throwable): String =
    val out = java.io.StringWriter()
    error.printStackTrace(java.io.PrintWriter(out, true))
    out.toString

  // The tests below run on simulated time.

  private def answering(seen: Ref[IO, List[Request[IO]]], delay: Request[IO] => IO[Unit]): Client[IO] =
    Client.fromHttpApp(HttpApp[IO] { request =>
      seen.update(request :: _) *> delay(request).as(
        Response[IO]()
          .withEntity(body(request.uri.path.renderString))
          .withContentType(
            `Content-Type`(
              if request.uri.path.renderString.endsWith("version") then MediaType.text.plain
              else MediaType.application.json
            )
          )
      )
    })

  test("concurrent requests share one scrape") {
    TestControl.executeEmbed {
      for
        seen    <- Ref[IO].of(List.empty[Request[IO]])
        results <- exporter(answering(seen, _ => IO.sleep(1.second))).use(c =>
          List.fill(3)(get(c)).parSequence
        )
        requests <- seen.get
      yield expect.same(requests.size, 3) and
        expect.same(results.map(_._1), List.fill(3)(Status.Ok)) and
        expect.same(results.map(_._2).distinct.size, 1)
    }
  }

  test("a caller giving up does not affect the others sharing its scrape") {
    TestControl.executeEmbed {
      Ref[IO].of(List.empty[Request[IO]]).flatMap { seen =>
        exporter(answering(seen, _ => IO.sleep(2.seconds))).use { client =>
          for
            first  <- get(client).start
            _      <- IO.sleep(500.millis)
            second <- get(client).start
            _      <- IO.sleep(500.millis)
            _      <- first.cancel
            result <- second.joinWithNever
            sent   <- seen.get
          yield expect.same(result._1, Status.Ok) and expect.same(sent.size, 3)
        }
      }
    }
  }

  test("answers 503 shortly before the timeout Prometheus announces") {
    TestControl.executeEmbed {
      Ref[IO].of(List.empty[Request[IO]]).flatMap { seen =>
        exporter(answering(seen, _ => IO.never)).use { client =>
          val announced = Request[IO](uri = uri"/metrics")
            .putHeaders(Header.Raw(ci"X-Prometheus-Scrape-Timeout-Seconds", "5"))
          for
            usual <- get(client).timed
            told  <- get(client, announced).timed
          yield expect.same(usual._2._1, Status.ServiceUnavailable) and expect.same(usual._1, 10.seconds) and
            expect.same(told._2._1, Status.ServiceUnavailable) and expect.same(told._1, 4500.millis)
        }
      }
    }
  }

  test("a hung scrape is abandoned after the limit, and the next request starts a new one") {
    TestControl.executeEmbed {
      for
        seen   <- Ref[IO].of(List.empty[Request[IO]])
        hang   <- Ref[IO].of(true)
        result <- exporter(answering(seen, _ => hang.get.flatMap(IO.never[Unit].whenA(_)))).use { client =>
          for
            first  <- get(client)
            _      <- hang.set(false)
            joined <- get(client)
            _      <- IO.sleep(Routes.ScrapeLimit)
            after  <- get(client)
          yield (first._1, joined._1, after._1)
        }
        sent <- seen.get
      yield expect.same(result, (Status.ServiceUnavailable, Status.ServiceUnavailable, Status.Ok)) and
        expect.same(sent.size, 6)
    }
  }

  test("a caller still waiting at shutdown gets an answer") {
    TestControl.executeEmbed {
      for
        seen              <- Ref[IO].of(List.empty[Request[IO]])
        (client, release) <- exporter(answering(seen, _ => IO.never)).allocated
        waiting           <- get(client).start
        _                 <- IO.sleep(1.second)
        _                 <- release
        result            <- waiting.joinWithNever.timed
      yield expect.same(result._2._1, Status.InternalServerError) and expect.same(result._1, Duration.Zero)
    }
  }

  test("a failed scrape is not reused") {
    // Only maindata fails: a failure elsewhere could cancel the maindata request before it is sent.
    def status(path: String) = if path.endsWith("/sync/maindata") then Status.BadGateway else Status.Ok
    for
      seen <- Ref[IO].of(List.empty[Request[IO]])
      _    <- exporter(fake(seen, status)).use(c => get(c) *> get(c))
      sent <- seen.get
    yield expect(clue(sent.count(_.uri.path.renderString.endsWith("/sync/maindata"))) == 2)
  }
