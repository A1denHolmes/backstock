package com.aidenholmes.backstock.security;

import org.jspecify.annotations.Nullable;

record JvmMetrics(
        @Nullable Double cpuSeconds,
        @Nullable Double averageCpuCores,
        double heapUsedBeforeMiB,
        double heapUsedAfterMiB,
        double heapCommittedMiB,
        @Nullable Long gcCollectionCount,
        @Nullable Long gcCollectionTimeMillis) {

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final double BYTES_PER_MIB = 1024.0 * 1024.0;

    static JvmMetrics from(BenchmarkRun run) {
        JvmSnapshot before = run.before();
        JvmSnapshot after = run.after();

        Long deltaCpuNanos = delta(before.processCpuNanos(), after.processCpuNanos());
        Double cpuSeconds = deltaCpuNanos != null ? deltaCpuNanos / NANOS_PER_SECOND : null;
        long wallClockNanos = run.result().elapsedNanos();
        Double averageCpuCores = null;
        if (wallClockNanos > 0 && deltaCpuNanos != null) {
            averageCpuCores = (double) deltaCpuNanos / wallClockNanos;
        }

        double heapUsedBeforeMiB = before.heapUsedBytes() / BYTES_PER_MIB;
        double heapUsedAfterMiB = after.heapUsedBytes() / BYTES_PER_MIB;
        double heapCommittedMiB = after.heapCommittedBytes() / BYTES_PER_MIB;

        Long gcCollectionCount = delta(before.gcCollectionCount(), after.gcCollectionCount());
        Long gcCollectionTimeMillis = delta(before.gcCollectionTimeMillis(), after.gcCollectionTimeMillis());

        return new JvmMetrics(
                cpuSeconds,
                averageCpuCores,
                heapUsedBeforeMiB,
                heapUsedAfterMiB,
                heapCommittedMiB,
                gcCollectionCount,
                gcCollectionTimeMillis);
    }

    private static @Nullable Long delta(@Nullable Long before, @Nullable Long after) {
        if (before == null || after == null || before > after) {
            return null;
        }
        return after - before;
    }
}
