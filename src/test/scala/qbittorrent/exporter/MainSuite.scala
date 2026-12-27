package qbittorrent.exporter

import cats.effect.IO
import cats.effect.testkit.TestControl
import org.http4s.Status
import org.http4s.implicits.*
import org.typelevel.log4cats.testing.StructuredTestingLogger
import org.typelevel.log4cats.testing.StructuredTestingLogger.{LogMessage, WARN}
import weaver.SimpleIOSuite

object MainSuite extends SimpleIOSuite:

  /** What the connection check logs last, given how reading the version turns out. */
  private def outcome(read: IO[String]): IO[Option[LogMessage]] =
    val client = new QbtClient[IO]:
      def version     = read
      def preferences = IO.never
      def mainData    = IO.never
    val logger = StructuredTestingLogger.impl[IO]()
    TestControl.executeEmbed(
      Main.checkConnection(client, uri"http://qbt")(using logger) *> logger.logged.map(_.lastOption)
    )

  test("the connection check reports the version") {
    outcome(IO.pure("v5.3.1")).map(entry => expect(clue(entry).exists(_.message.contains("v5.3.1"))))
  }

  test("the connection check says so when qBittorrent does not answer") {
    outcome(IO.never).map(entry =>
      expect.same(entry, Some(WARN("qBittorrent did not answer within 10 seconds", None)))
    )
  }

  test("the connection check logs the cause of a connection failure") {
    val cause = java.net.UnknownHostException("qbt")
    outcome(IO.raiseError(ApiError.Transport("/app/version", cause)))
      .map(entry => expect(clue(entry).flatMap(_.throwOpt).exists(_.getCause == cause)))
  }

  test("the connection check explains a rejected key") {
    outcome(IO.raiseError(ApiError.Rejected("/app/version", Status.Forbidden)))
      .map(entry => expect(clue(entry).exists(_.message.contains("QBITTORRENT_API_KEY"))))
  }
