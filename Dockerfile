FROM --platform=$BUILDPLATFORM sbtscala/scala-sbt:eclipse-temurin-21.0.13_9_1.13.1_3.9.0 AS build
WORKDIR /src
COPY project/build.properties project/plugins.sbt project/
COPY build.sbt .
RUN sbt update
COPY . .
RUN sbt stage

FROM eclipse-temurin:21-jre
COPY --from=build /src/target/universal/stage /opt/qbittorrent-exporter
USER 65534:65534
EXPOSE 17871
ENTRYPOINT ["/opt/qbittorrent-exporter/bin/qbittorrent-exporter"]
