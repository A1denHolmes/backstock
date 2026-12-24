package com.aidenholmes.backstock.security;

import java.util.Formatter;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

final class BenchmarkReportFormatter {
    private static final double NANOS_PER_MILLISECOND = 1_000_000.0;

    private BenchmarkReportFormatter() {}

    static String format(BenchmarkReport report) {
        return switch (report.config().format()) {
            case TEXT -> formatText(report);
            case CSV -> formatCsv(report);
        };
    }

    private static String formatText(BenchmarkReport report) {
        try (Formatter out = new Formatter(Locale.ROOT)) {
            out.format("=== %s ===%n%n", report.config().scenario());
            out.format("Duration:     %.2f s%n", report.elapsedSeconds());
            out.format("Attempts:     %d%n", report.attempts());
            out.format("Successful:   %d%n", report.successful());
            out.format("Timeouts:     %d%n", report.timeouts());
            if (report.timeoutRatePercent() != null) {
                out.format("Timeout rate: %.2f%%%n", report.timeoutRatePercent());
            } else {
                out.format("Timeout rate: N/A%n");
            }
            if (report.throughput() != null) {
                out.format("Throughput:   %.2f ops/s%n", report.throughput());
            } else {
                out.format("Throughput:   N/A%n");
            }
            out.format("%n");

            if (report.latency() == null) {
                out.format("Latency (ms): N/A%n");
            } else {
                appendLatencyStats(out, report.latency());
            }
            return out.toString();
        }
    }

    private static String formatCsv(BenchmarkReport report) {
        BenchmarkConfig config = report.config();
        return String.join(
                ",",
                config.scenario().name(),
                String.valueOf(config.permits()),
                String.valueOf(config.workers()),
                String.valueOf(config.acquireTimeout().toMillis()),
                String.valueOf(config.warmupDuration().toSeconds()),
                String.valueOf(config.measurementDuration().toSeconds()),
                formatCsvDouble(report.elapsedSeconds()),
                String.valueOf(report.attempts()),
                String.valueOf(report.successful()),
                String.valueOf(report.timeouts()),
                formatCsvDouble(report.timeoutRatePercent()),
                formatCsvDouble(report.throughput()),
                formatCsvLatency(report.latency()));
    }

    private static String formatCsvLatency(@Nullable LatencyStats stats) {
        if (stats == null) {
            return ",,,,,";
        }

        return String.format(
                Locale.ROOT,
                "%.2f,%.2f,%.2f,%.2f,%.2f,%.2f",
                stats.min() / NANOS_PER_MILLISECOND,
                stats.average() / NANOS_PER_MILLISECOND,
                stats.max() / NANOS_PER_MILLISECOND,
                stats.p50() / NANOS_PER_MILLISECOND,
                stats.p95() / NANOS_PER_MILLISECOND,
                stats.p99() / NANOS_PER_MILLISECOND);
    }

    private static String formatCsvDouble(@Nullable Double value) {
        return value != null ? String.format(Locale.ROOT, "%.2f", value) : "";
    }

    private static void appendLatencyStats(Formatter out, LatencyStats stats) {
        out.format("Latency (ms):%n");
        out.format("%-7s %-7s %-7s %-7s %-7s %s%n", "Min", "Avg", "Max", "P50", "P95", "P99");
        out.format(
                "%-7.2f %-7.2f %-7.2f %-7.2f %-7.2f %.2f%n",
                stats.min() / NANOS_PER_MILLISECOND,
                stats.average() / NANOS_PER_MILLISECOND,
                stats.max() / NANOS_PER_MILLISECOND,
                stats.p50() / NANOS_PER_MILLISECOND,
                stats.p95() / NANOS_PER_MILLISECOND,
                stats.p99() / NANOS_PER_MILLISECOND);
    }
}
