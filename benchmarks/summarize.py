import csv
import sys
from collections import defaultdict
from collections.abc import Callable, Iterable, Iterator, Sequence
from dataclasses import dataclass
from math import isfinite
from statistics import median
from typing import TextIO

type Table = list[list[str]]
type CsvRow = dict[str, str]
type Configuration = tuple[str, int, int, int, int, int]
type Groups = dict[Configuration, list[CsvRow]]

REQUIRED_COLUMNS = {
    "scenario",
    "permits",
    "workers",
    "acquire_timeout_ms",
    "warmup_seconds",
    "measurement_seconds",
    "attempts",
    "throughput_ops_per_sec",
    "p50_ms",
    "p95_ms",
    "p99_ms",
    "timeout_rate_percent",
    "average_cpu_cores",
    "peak_rss_kib",
    "gc_collection_count",
    "gc_collection_time_ms",
}


@dataclass(frozen=True)
class BenchmarkSummary:
    runs: int
    total_attempts: int
    throughput_median: float | None
    throughput_min: float | None
    throughput_max: float | None
    p50_ms: float | None
    p95_ms: float | None
    p99_ms: float | None
    timeout_rate_percent: float | None
    average_cpu_cores: float | None
    peak_rss_kib: int
    gc_collection_count: float | None
    gc_collection_time_ms: float | None


def read_rows(source: TextIO) -> Iterator[CsvRow]:
    reader = csv.reader(source, strict=True)
    headers = next(reader, [])
    validate_headers(headers)

    for row_number, row in enumerate(reader, start=2):
        if len(row) != len(headers):
            raise ValueError(f"Expected {len(headers)} fields in CSV row {row_number}, got {len(row)}")
        yield dict(zip(headers, row, strict=True))


def validate_headers(fieldnames: Sequence[str]) -> None:
    if not fieldnames:
        raise ValueError("No benchmark results found")

    unique_columns = set(fieldnames)
    if len(unique_columns) < len(fieldnames):
        raise ValueError("Duplicate column names")

    missing = REQUIRED_COLUMNS - unique_columns
    if missing:
        raise ValueError(f"Missing required columns: {", ".join(sorted(missing))}")


def summarize(rows: list[CsvRow]) -> BenchmarkSummary:
    return BenchmarkSummary(
        runs=len(rows),
        total_attempts=sum(int(row["attempts"]) for row in rows),
        throughput_median=aggregate_metric(rows, "throughput_ops_per_sec"),
        throughput_min=aggregate_metric(rows, "throughput_ops_per_sec", min),
        throughput_max=aggregate_metric(rows, "throughput_ops_per_sec", max),
        p50_ms=aggregate_metric(rows, "p50_ms"),
        p95_ms=aggregate_metric(rows, "p95_ms"),
        p99_ms=aggregate_metric(rows, "p99_ms"),
        timeout_rate_percent=aggregate_metric(rows, "timeout_rate_percent"),
        average_cpu_cores=aggregate_metric(rows, "average_cpu_cores"),
        peak_rss_kib=max(int(row["peak_rss_kib"]) for row in rows),
        gc_collection_count=aggregate_metric(rows, "gc_collection_count"),
        gc_collection_time_ms=aggregate_metric(rows, "gc_collection_time_ms"),
    )


def aggregate_metric(
    rows: list[CsvRow],
    column: str,
    operation: Callable[[Iterable[float]], float] = median,
) -> float | None:
    values = []
    for row in rows:
        value = row[column]
        if value == "":
            continue

        try:
            parsed_value = float(value)
        except ValueError as error:
            raise ValueError(f"Invalid value for {column}: {value!r}") from error
        if not isfinite(parsed_value):
            raise ValueError(f"Non-finite value for {column}: {value!r}")

        values.append(parsed_value)

    return operation(values) if len(values) == len(rows) else None


def format_metric(value: float | None) -> str:
    return "N/A" if value is None else f"{value:.2f}"


def group_results(rows: Iterable[CsvRow]) -> Groups:
    groups = defaultdict(list)

    for row in rows:
        configuration = (
            row["scenario"],
            int(row["permits"]),
            int(row["workers"]),
            int(row["acquire_timeout_ms"]),
            int(row["warmup_seconds"]),
            int(row["measurement_seconds"]),
        )
        groups[configuration].append(row)

    if not groups:
        raise ValueError("No benchmark results found")

    return groups


def build_table(groups: Groups) -> Table:
    headers = [
        "Scenario",
        "Permits",
        "Workers",
        "Timeout ms",
        "Warmup s",
        "Measure s",
        "Runs",
        "Total attempts",
        "Ops/s",
        "Min ops/s",
        "Max ops/s",
        "P50 ms",
        "P95 ms",
        "P99 ms",
        "Timeout %",
        "CPU cores",
        "RSS MiB",
        "GC count",
        "GC ms",
    ]

    table = [headers]

    for configuration, rows in groups.items():
        summary = summarize(rows)
        row = [
            *(str(value) for value in configuration),
            str(summary.runs),
            str(summary.total_attempts),
            format_metric(summary.throughput_median),
            format_metric(summary.throughput_min),
            format_metric(summary.throughput_max),
            format_metric(summary.p50_ms),
            format_metric(summary.p95_ms),
            format_metric(summary.p99_ms),
            format_metric(summary.timeout_rate_percent),
            format_metric(summary.average_cpu_cores),
            format_metric(summary.peak_rss_kib / 1024),
            format_metric(summary.gc_collection_count),
            format_metric(summary.gc_collection_time_ms),
        ]
        table.append(row)

    return table


def print_table(table: Table) -> None:
    widths = [max(len(cell) for cell in column) for column in zip(*table, strict=True)]

    for row_index, row in enumerate(table):
        formatted_cells = []

        for column_index, (cell, width) in enumerate(zip(row, widths)):
            formatted_cells.append(f"{cell:<{width}}" if column_index == 0 else f"{cell:>{width}}")

        print("  ".join(formatted_cells))
        if row_index == 0:
            print("  ".join("-" * width for width in widths))


def main() -> None:
    try:
        rows = read_rows(sys.stdin)
        groups = group_results(rows)
        table = build_table(groups)
    except (ValueError, csv.Error) as error:
        print(f"Failed to read benchmark results: {error}", file=sys.stderr)
        sys.exit(1)
    print_table(table)


if __name__ == "__main__":
    main()
