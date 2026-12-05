package qbittorrent.exporter

/** A minimal renderer for gauges in the Prometheus text exposition format. */
object Prometheus:

  final case class Sample(value: Double, labels: List[(String, String)] = Nil)

  final case class Gauge(name: String, help: String, samples: List[Sample])

  /** Appends everything to one buffer: with thousands of torrents, intermediate strings dominate the cost of
    * a scrape.
    */
  def render(gauges: List[Gauge]): String =
    val out = new java.lang.StringBuilder
    gauges.foreach(appendGauge(out, _))
    out.toString

  private def appendGauge(out: java.lang.StringBuilder, gauge: Gauge): Unit =
    out.append("# HELP ").append(gauge.name).append(' ').append(gauge.help).append('\n')
    out.append("# TYPE ").append(gauge.name).append(" gauge\n")
    unique(gauge.samples).foreach { sample =>
      out.append(gauge.name)
      appendLabels(out, sample.labels)
      out.append(' ').append(number(sample.value)).append('\n'): Unit
    }

  // Prometheus rejects a scrape containing the same series twice, which happens when two torrents share a
  // name. As with a mutable gauge, the last value wins, and it takes the position of the last occurrence.
  private def unique(samples: List[Sample]): Iterable[Sample] =
    if samples.sizeIs <= 1 then samples
    else
      val series = scala.collection.mutable.LinkedHashMap.empty[List[(String, String)], Sample]
      samples.foreach { sample =>
        series.remove(sample.labels): Unit
        series.update(sample.labels, sample)
      }
      series.values

  private def appendLabels(out: java.lang.StringBuilder, labels: List[(String, String)]): Unit =
    if labels.nonEmpty then
      var separator = '{'
      labels.foreach { (key, value) =>
        out.append(separator).append(key).append("=\"").append(escape(value)).append('"'): Unit
        separator = ','
      }
      out.append('}'): Unit

  private def escape(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

  private def number(value: Double): String =
    if value.isPosInfinity then "+Inf"
    else if value.isNegInfinity then "-Inf"
    else value.toString
