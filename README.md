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
While the package is private, run `docker login ghcr.io` first.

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
| `QBITTORRENT_BASE_URL` | The qBittorrent base URL.                               | see below   |
| `QBITTORRENT_PROTOCOL` | Protocol. Ignored when `QBITTORRENT_BASE_URL` is set.   | `http`      |
| `QBITTORRENT_HOST`     | Host. Ignored when `QBITTORRENT_BASE_URL` is set.       | `localhost` |
| `QBITTORRENT_PORT`     | Port. Ignored when `QBITTORRENT_BASE_URL` is set.       | `8080`      |
| `LOG_LEVEL`            | Log level of the exporter.                              | `INFO`      |

## Migrating from the Java exporter

- Replace `QBITTORRENT_USERNAME` and `QBITTORRENT_PASSWORD` with `QBITTORRENT_API_KEY`.
- A `global_ratio` of `-` (no transfer history yet) is reported as `0` instead of failing the scrape.
- Torrents sharing a name produce one series per metric; the last one wins.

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
