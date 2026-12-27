FROM --platform=$BUILDPLATFORM sbtscala/scala-sbt:eclipse-temurin-25.0.5.1_2_1.13.2_3.10.1 AS build
WORKDIR /src
COPY project/build.properties project/plugins.sbt project/
COPY build.sbt .
RUN sbt update
COPY . .
# The staged start script is executable by its owner only, but the image runs as another user.
RUN sbt stage && chmod -R a+rX target/universal/stage

FROM eclipse-temurin:25-jre
COPY --from=build /src/target/universal/stage /opt/qbittorrent-exporter
# Settings for a small footprint: a single-threaded collector, a heap that is handed back after use, and no
# optimising compiler. Setting JAVA_OPTS on the container replaces all of them.
ENV JAVA_OPTS="-XX:+UseSerialGC -Xms16m -Xmx256m -XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40 -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError"
USER 65534:65534
EXPOSE 17871
ENTRYPOINT ["/opt/qbittorrent-exporter/bin/qbittorrent-exporter"]
