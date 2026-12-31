import csv
import subprocess
import sys
import unittest
from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path

from summarize import (
    BenchmarkSummary,
    aggregate_metric,
    build_table,
    group_results,
    print_table,
    read_rows,
    summarize,
)

ROW = {
    "scenario": "ENCODE",
    "permits": "2",
    "workers": "4",
    "acquire_timeout_ms": "500",
    "warmup_seconds": "10",
    "measurement_seconds": "30",
    "attempts": "285",
    "throughput_ops_per_sec": "9.5",
    "p50_ms": "41",
    "p95_ms": "53",
    "p99_ms": "64",
    "timeout_rate_percent": "0",
    "average_cpu_cores": "1.25",
    "peak_rss_kib": "1536",
    "gc_collection_count": "3",
    "gc_collection_time_ms": "17",
}


def csv_text(*rows):
    output = StringIO()
    writer = csv.DictWriter(output, fieldnames=rows[0] if rows else ROW, lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    return output.getvalue()


class AggregateMetricTest(unittest.TestCase):

    def test_returns_median_of_three_values(self):
        rows = [
            {"p95_ms": "45.2"},
            {"p95_ms": "51.4"},
            {"p95_ms": "48.3"},
        ]

        self.assertEqual(48.3, aggregate_metric(rows, "p95_ms"))

    def test_returns_none_when_any_value_is_missing(self):
        for values in (["45.2", "", "48.3"], ["", "", ""]):
            with self.subTest(values=values):
                rows = [{"p95_ms": item} for item in values]
                self.assertIsNone(aggregate_metric(rows, "p95_ms"))

    def test_includes_zero_in_aggregation(self):
        rows = [
            {"p95_ms": "0"},
            {"p95_ms": "10"},
        ]

        self.assertEqual(5.0, aggregate_metric(rows, "p95_ms"))

    def test_rejects_invalid_values_even_with_missing_data(self):
        invalid_values = ["abc", "NaN", "Infinity", "-Infinity", "1e999"]
        for value in invalid_values:
            for values in ([value, ""], ["", value]):
                with self.subTest(values=values):
                    rows = [{"p95_ms": item} for item in values]
                    with self.assertRaises(ValueError):
                        aggregate_metric(rows, "p95_ms")


class ReadRowsTest(unittest.TestCase):

    def test_reads_reordered_columns_and_preserves_empty_cells(self):
        row = dict(reversed(ROW.items()), p95_ms="", extra="a,b")
        self.assertEqual([row], list(read_rows(StringIO(csv_text(row)))))

    def test_rejects_invalid_headers(self):
        missing = {key: value for key, value in ROW.items() if key not in {"attempts", "p95_ms"}}
        cases = [
            ("", "No benchmark results found"),
            ("scenario," + csv_text(), "Duplicate column names"),
            (csv_text(missing), "Missing required columns: attempts, p95_ms"),
        ]
        for data, message in cases:
            with self.subTest(message=message), self.assertRaisesRegex(ValueError, message):
                list(read_rows(StringIO(data)))

    def test_reports_wrong_field_count(self):
        for count in (15, 17):
            data = csv_text(ROW) + ",".join(["x"] * count) + "\n"
            message = f"Expected 16 fields in CSV row 3, got {count}"
            with self.subTest(count=count), self.assertRaisesRegex(ValueError, message):
                list(read_rows(StringIO(data)))

    def test_rejects_unclosed_quotes(self):
        with self.assertRaises(csv.Error):
            list(read_rows(StringIO(csv_text() + '"unfinished')))


class GroupResultsTest(unittest.TestCase):

    def test_groups_interleaved_runs(self):
        other = dict(ROW, permits="6")
        repeat = dict(ROW, p50_ms="45")
        groups = group_results(iter([ROW, other, repeat]))

        self.assertEqual({
            ("ENCODE", 2, 4, 500, 10, 30): [ROW, repeat],
            ("ENCODE", 6, 4, 500, 10, 30): [other],
        }, groups)

    def test_separates_distinct_configurations(self):
        changes = {
            "scenario": "MATCH_VALID",
            "permits": "3",
            "workers": "8",
            "acquire_timeout_ms": "100",
            "warmup_seconds": "5",
            "measurement_seconds": "60",
        }
        for key, value in changes.items():
            with self.subTest(key=key):
                self.assertEqual(2, len(group_results([ROW, ROW | {key: value}])))


class SummarizeTest(unittest.TestCase):

    def test_summarizes_each_metric_across_runs(self):
        rows = [
            ROW,
            dict(ROW, attempts="3100", throughput_ops_per_sec="100", p50_ms="21", p95_ms="55",
                 p99_ms="61", timeout_rate_percent="3.2", average_cpu_cores="1.5",
                 peak_rss_kib="4096", gc_collection_count="4", gc_collection_time_ms="16"),
            dict(ROW, attempts="2500", throughput_ops_per_sec="82.3", p50_ms="30", p95_ms="58",
                 p99_ms="60", timeout_rate_percent="1.2", average_cpu_cores="1.75",
                 peak_rss_kib="2048", gc_collection_count="5", gc_collection_time_ms="15"),
        ]
        expected = BenchmarkSummary(
            runs=3,
            total_attempts=5885,
            throughput_median=82.3,
            throughput_min=9.5,
            throughput_max=100,
            p50_ms=30,
            p95_ms=55,
            p99_ms=61,
            timeout_rate_percent=1.2,
            average_cpu_cores=1.5,
            peak_rss_kib=4096,
            gc_collection_count=4,
            gc_collection_time_ms=16,
        )
        self.assertEqual(expected, summarize(rows))

    def test_keeps_missing_metrics_independent(self):
        other = dict(ROW, throughput_ops_per_sec="", p95_ms="", gc_collection_count="4")
        summary = summarize([ROW, other])

        self.assertIsNone(summary.throughput_median)
        self.assertIsNone(summary.throughput_min)
        self.assertIsNone(summary.throughput_max)
        self.assertIsNone(summary.p95_ms)
        self.assertEqual(41, summary.p50_ms)
        self.assertEqual(0, summary.timeout_rate_percent)
        self.assertEqual(3.5, summary.gc_collection_count)


class TableTest(unittest.TestCase):

    def test_maps_results_to_the_correct_columns(self):
        other = dict(ROW, scenario="MATCH_VALID", average_cpu_cores="")
        repeat = dict(ROW, throughput_ops_per_sec="11.5", attempts="345")
        table = build_table(group_results([ROW, other, repeat]))

        self.assertEqual([
            ["Scenario", "Permits", "Workers", "Timeout ms", "Warmup s", "Measure s",
             "Runs", "Total attempts", "Ops/s", "Min ops/s", "Max ops/s", "P50 ms",
             "P95 ms", "P99 ms", "Timeout %", "CPU cores", "RSS MiB", "GC count", "GC ms"],
            ["ENCODE", "2", "4", "500", "10", "30", "2", "630", "10.50", "9.50", "11.50",
             "41.00", "53.00", "64.00", "0.00", "1.25", "1.50", "3.00", "17.00"],
            ["MATCH_VALID", "2", "4", "500", "10", "30", "1", "285", "9.50", "9.50", "9.50",
             "41.00", "53.00", "64.00", "0.00", "N/A", "1.50", "3.00", "17.00"],
        ], table)

    def test_aligns_headers_and_values(self):
        with redirect_stdout(StringIO()) as output:
            print_table([["ID", "Runs", "N"], ["A", "1", "123"], ["LONG", "22", "4"]])

        self.assertEqual(
            "ID    Runs    N\n"
            "----  ----  ---\n"
            "A        1  123\n"
            "LONG    22    4\n",
            output.getvalue(),
        )


class CliTest(unittest.TestCase):

    @staticmethod
    def run_cli(data):
        return subprocess.run(
            [sys.executable, "-B", str(Path(__file__).with_name("summarize.py"))],
            input=data,
            capture_output=True,
            text=True,
            timeout=10,
            check=False,
        )

    def test_prints_summary_on_success(self):
        result = self.run_cli(csv_text(ROW, ROW))

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("", result.stderr)
        lines = result.stdout.splitlines()
        self.assertEqual(3, len(lines))
        self.assertIn("Total attempts", lines[0])
        self.assertEqual(["ENCODE", "2", "4", "500", "10", "30", "2", "570"], lines[2].split()[:8])

    def test_reports_input_errors_without_partial_output(self):
        cases = [
            (csv_text(), "No benchmark results found"),
            (csv_text(ROW, dict(ROW, permits="oops")), "oops"),
            (csv_text(ROW, dict(ROW, attempts="bad")), "bad"),
            (csv_text(ROW, dict(ROW, permits="3", p95_ms="NaN")), "p95_ms"),
            (csv_text(ROW) + '"unfinished', "unexpected end of data"),
        ]
        for data, message in cases:
            with self.subTest(message=message):
                result = self.run_cli(data)
                self.assertEqual(1, result.returncode)
                self.assertEqual("", result.stdout)
                self.assertTrue(result.stderr.startswith("Failed to read benchmark results: "))
                self.assertIn(message, result.stderr)
                self.assertNotIn("Traceback", result.stderr)


if __name__ == "__main__":
    unittest.main()
