# qbittorrent-exporter

A Prometheus exporter for qBittorrent, written in Scala 3 on the Typelevel stack (cats-effect, http4s, circe,
ciris, log4cats), tested with weaver. It is a rewrite of
[caseyscarborough/qbittorrent-exporter](https://github.com/caseyscarborough/qbittorrent-exporter) and exposes
the same metrics, so the
[qbittorrent-grafana-dashboard](https://github.com/caseyscarborough/qbittorrent-grafana-dashboard) should keep
working.

**Requires qBittorrent 5.2.0 or newer**, as authentication uses an API key, sent as
`Authorization: Bearer <key>`.

## Getting an API key

In the qBittorrent WebUI settings, open the WebUI tab and use the generate button in the "API Key" section.
Alternatively, log in once with your username and password and call `POST /api/v2/app/rotateAPIKey` with the
session cookie; the key is returned as `apiKey` in the JSON response.

The key starts with `qbt_`. Generating a new one replaces, and invalidates, the previous one.

## Usage

Images for `linux/amd64` and `linux/arm64` are published to the GitHub Container Registry on every push to
`main` (tags `latest` and `main`) and for every release. Docker picks the matching platform automatically.

```bash
docker run \
    --name=qbittorrent-exporter \
    -e QBITTORRENT_API_KEY=qbt_xxxxxxxxxxxxxxxxxxxxxxxxxxxx \
    -e QBITTORRENT_BASE_URL=http://192.168.1.100:8080 \
    -p 17871:17871 \
    ghcr.io/toastyice/qbittorrent-exporter-scala:latest
```

To build the image yourself instead, run `docker build -t qbittorrent-exporter .`

Metrics are served on `http://<host>:17871/metrics`.

## Configuration

| Environment variable   | Function                                                | Default     |
|------------------------|---------------------------------------------------------|-------------|
| `QBITTORRENT_API_KEY`  | The qBittorrent API key. **Required.**                  | none        |
| `QBITTORRENT_BASE_URL` | The qBittorrent base URL, without a username or password. | see below   |
| `QBITTORRENT_PROTOCOL` | `http` or `https`. Ignored when `QBITTORRENT_BASE_URL` is set. | `http`      |
| `QBITTORRENT_HOST`     | Host. Ignored when `QBITTORRENT_BASE_URL` is set.       | `localhost` |
| `QBITTORRENT_PORT`     | Port. Ignored when `QBITTORRENT_BASE_URL` is set.       | `8080`      |
| `LOG_LEVEL`            | Log level of the exporter.                              | `INFO`      |

## Behaviour under load

Requests arriving while a scrape is running share its result. A request waits slightly less than the timeout
Prometheus announces (10 seconds without one) and then gets a 503. A scrape fails with a 500 when qBittorrent
takes more than 30 seconds to start answering a request, and is abandoned after about 60 seconds in any case.

## Migrating from the Java exporter

- Replace `QBITTORRENT_USERNAME` and `QBITTORRENT_PASSWORD` with `QBITTORRENT_API_KEY`.
- A `global_ratio` of `-` (no transfer history yet) is reported as `0` instead of failing the scrape.
- Torrents sharing a name produce one series per metric; the last one wins.

## Memory

The image sets `JAVA_OPTS` for a small footprint, including a 256 MB heap limit. Memory use grows with the
number of torrents. If the exporter exits with `OutOfMemoryError`, raise the limit; use a restart policy such as
`--restart unless-stopped` so that it comes back by itself. Setting `JAVA_OPTS` replaces all the defaults, so
repeat the ones you want to keep:

```bash
-e JAVA_OPTS="-XX:+UseSerialGC -Xms16m -Xmx512m -XX:MinHeapFreeRatio=20 -XX:MaxHeapFreeRatio=40 -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError"
```

For reference, with 5000 torrents a 64 MB heap ran out of memory and 128 MB was enough in testing.

On a busy host, cats-effect may log a warning that the app's responsiveness to a new asynchronous event was in
excess of 100 milliseconds. Scrapes still succeed. Removing `-XX:TieredStopAtLevel=1` from `JAVA_OPTS` made
scrapes of 5000 torrents about 13% faster in testing, at the cost of roughly 100 MB more memory.

## Prometheus

```yml
scrape_configs:
  - job_name: 'qbittorrent'
    static_configs:
      - targets: ['192.168.1.100:17871']
```

## Development

With a JDK (17 or newer) and sbt:

```bash
sbt test
QBITTORRENT_API_KEY=qbt_... sbt run
```
