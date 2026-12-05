package qbittorrent.exporter

import qbittorrent.exporter.Prometheus.{Gauge, Sample}
import weaver.FunSuite

object PrometheusSuite extends FunSuite:

  test("renders help, type, labels and values") {
    val gauge = Gauge("g", "Help", List(Sample(2, List("a" -> "x", "b" -> "y"))))
    expect.same(Prometheus.render(List(gauge)), "# HELP g Help\n# TYPE g gauge\ng{a=\"x\",b=\"y\"} 2.0\n")
  }

  test("escapes label values") {
    val gauge = Gauge("g", "Help", List(Sample(1, List("name" -> "a\\b\"c\nd"))))
    expect(Prometheus.render(List(gauge)).contains("""g{name="a\\b\"c\nd"} 1.0"""))
  }

  test("emits each series once, keeping the last value") {
    val label = List("name" -> "same")
    val out   = Prometheus.render(List(Gauge("g", "Help", List(Sample(1, label), Sample(2, label)))))
    expect.same(out.linesIterator.filterNot(_.startsWith("#")).toList, List("""g{name="same"} 2.0"""))
  }
