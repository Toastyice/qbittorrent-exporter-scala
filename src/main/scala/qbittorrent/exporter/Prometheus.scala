package qbittorrent.exporter

/** A minimal renderer for gauges in the Prometheus text exposition format. */
object Prometheus:

  final case class Sample(value: Double, labels: List[(String, String)] = Nil)

  final case class Gauge(name: String, help: String, samples: List[Sample])

  def render(gauges: List[Gauge]): String =
    gauges.map(renderGauge).mkString

  private def renderGauge(gauge: Gauge): String =
    // Prometheus rejects a scrape containing the same series twice, which happens when two torrents share a
    // name. As with a mutable gauge, the last value wins.
    val series = gauge.samples.reverse.distinctBy(_.labels).reverse
    val lines = series.map(sample => s"${gauge.name}${renderLabels(sample.labels)} ${number(sample.value)}\n")
    s"# HELP ${gauge.name} ${gauge.help}\n# TYPE ${gauge.name} gauge\n${lines.mkString}"

  private def renderLabels(labels: List[(String, String)]): String =
    if labels.isEmpty then ""
    else labels.map((key, value) => s"""$key="${escape(value)}"""").mkString("{", ",", "}")

  private def escape(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

  private def number(value: Double): String =
    if value.isPosInfinity then "+Inf"
    else if value.isNegInfinity then "-Inf"
    else value.toString
