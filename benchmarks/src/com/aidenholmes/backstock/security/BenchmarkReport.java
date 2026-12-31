package com.aidenholmes.backstock.security;

import org.jspecify.annotations.Nullable;

record BenchmarkReport(
        BenchmarkConfig config,
        double elapsedSeconds,
        long attempts,
        long successful,
        long timeouts,
        @Nullable Double timeoutRatePercent,
        @Nullable Double throughput,
        @Nullable LatencyStats latency,
        JvmMetrics jvmMetrics) {
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    @SuppressWarnings("checkstyle:MagicNumber")
    static BenchmarkReport from(BenchmarkConfig config, BenchmarkRun run) {
        BenchmarkResult result = run.result();
        double elapsedSeconds = result.elapsedNanos() / NANOS_PER_SECOND;
        long successful = result.timings().length;
        long timeouts = result.timeouts();
        long attempts = successful + timeouts;
        Double timeoutRatePercent = attempts != 0 ? 100.0 * timeouts / attempts : null;
        Double throughput = elapsedSeconds != 0 ? successful / elapsedSeconds : null;
        LatencyStats latency = successful != 0 ? LatencyStats.from(result.timings()) : null;
        JvmMetrics jvmMetrics = JvmMetrics.from(run);

        return new BenchmarkReport(
                config,
                elapsedSeconds,
                attempts,
                successful,
                timeouts,
                timeoutRatePercent,
                throughput,
                latency,
                jvmMetrics);
    }
}
