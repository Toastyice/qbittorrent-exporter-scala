package qbittorrent.exporter

import cats.effect.IO
import cats.syntax.all.*
import ciris.{ConfigKey, ConfigValue}
import weaver.SimpleIOSuite

object ConfigSuite extends SimpleIOSuite:

  private def load(variables: (String, String)*): IO[Config] =
    val env = variables.toMap
    Config
      .from { name =>
        val key = ConfigKey.env(name)
        env.get(name).fold(ConfigValue.missing(key))(ConfigValue.loaded(key, _))
      }
      .load[IO]

  test("defaults to localhost:8080") {
    load("QBITTORRENT_API_KEY" -> "k")
      .map(c => expect.same(c.baseUrl.renderString, "http://localhost:8080"))
  }

  test("builds the URL from its parts") {
    load("QBITTORRENT_API_KEY" -> "k", "QBITTORRENT_HOST" -> "qbt", "QBITTORRENT_PROTOCOL" -> "https")
      .map(c => expect.same(c.baseUrl.renderString, "https://qbt:8080"))
  }

  test("QBITTORRENT_BASE_URL takes precedence") {
    load(
      "QBITTORRENT_API_KEY"  -> "k",
      "QBITTORRENT_BASE_URL" -> "http://other:1",
      "QBITTORRENT_HOST"     -> "qbt",
    )
      .map(c => expect.same(c.baseUrl.renderString, "http://other:1"))
  }

  test("the API key is required and may not be blank") {
    load("QBITTORRENT_API_KEY" -> "  ").attempt.map(r => expect(r.isLeft))
  }

  test("a URL without a scheme is rejected") {
    load("QBITTORRENT_API_KEY" -> "k", "QBITTORRENT_BASE_URL" -> "qbt").attempt.map(r => expect(r.isLeft))
  }

  test("only http and https are accepted, so that a typo cannot send the API key in clear") {
    val key = "QBITTORRENT_API_KEY" -> "k"
    for
      protocol <- load(key, "QBITTORRENT_PROTOCOL" -> "htps").attempt
      baseUrl  <- load(key, "QBITTORRENT_BASE_URL" -> "ftp://qbt").attempt
      upper    <- load(key, "QBITTORRENT_PROTOCOL" -> "HTTPS").attempt
    yield expect(protocol.isLeft) and expect(baseUrl.isLeft) and expect(upper.isRight)
  }

  test("reads the API key and the port") {
    load("QBITTORRENT_API_KEY" -> " key ", "QBITTORRENT_PORT" -> "1234")
      .map(c =>
        expect.same(c.apiKey.value, "key") and expect.same(c.baseUrl.renderString, "http://localhost:1234")
      )
  }

  test("ports outside the valid range are rejected") {
    List("0", "65536", "99999", "http")
      .traverse(port => load("QBITTORRENT_API_KEY" -> "k", "QBITTORRENT_PORT" -> port).attempt)
      .map(results => forEach(results)(r => expect(r.isLeft)))
  }

  test("a URL with credentials is rejected, and no error repeats them") {
    List("https://user:hunter2@qbt", "https://user:hunter2@qbt:port", "ftp://user:hunter2@qbt")
      .traverse(url => load("QBITTORRENT_API_KEY" -> "k", "QBITTORRENT_BASE_URL" -> url).attempt)
      .map { results =>
        forEach(results) {
          case Left(error) => expect(!clue(error.getMessage).contains("hunter2"))
          case Right(_)    => failure("The URL was accepted")
        }
      }
  }

  test("the API key is not printed") {
    load("QBITTORRENT_API_KEY" -> "very-secret").map(c => expect(!c.toString.contains("very-secret")))
  }
