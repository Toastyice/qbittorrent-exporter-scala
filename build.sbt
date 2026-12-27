ThisBuild / scalaVersion := "3.10.1"
ThisBuild / organization := "qbittorrent"
ThisBuild / version      := "0.1.1"

lazy val root = (project in file("."))
  .enablePlugins(JavaAppPackaging)
  .settings(
    name := "qbittorrent-exporter",
    scalacOptions ++= Seq("-deprecation", "-feature", "-Wunused:all", "-Wvalue-discard", "-Werror"),
    libraryDependencies ++= Seq(
      "org.typelevel" %% "cats-effect"         % "3.7.1",
      "org.http4s"    %% "http4s-ember-client" % "0.23.39",
      "org.http4s"    %% "http4s-ember-server" % "0.23.39",
      "org.http4s"    %% "http4s-dsl"          % "0.23.39",
      "org.http4s"    %% "http4s-circe"        % "0.23.39",
      "io.circe"      %% "circe-core"          % "0.14.17",
      "io.circe"      %% "circe-parser"        % "0.14.17" % Test,
      "is.cir"        %% "ciris"               % "3.15.2",
      "org.typelevel" %% "log4cats-slf4j"      % "2.8.0",
      "ch.qos.logback" % "logback-classic"     % "1.6.10"  % Runtime,
      "org.typelevel" %% "weaver-cats"         % "0.13.2"  % Test,
      "org.typelevel" %% "cats-effect-testkit" % "3.7.1"   % Test,
      "org.typelevel" %% "log4cats-testing"    % "2.8.0"   % Test,
    ),
    testFrameworks += new TestFramework("weaver.framework.CatsEffect"),
    Compile / run / fork := true,
  )
