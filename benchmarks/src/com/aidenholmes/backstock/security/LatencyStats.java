package com.aidenholmes.backstock.security;

import java.util.Arrays;

record LatencyStats(long min, long max, double average, long p50, long p95, long p99) {
    private static final double P50 = 0.50;
    private static final double P95 = 0.95;
    private static final double P99 = 0.99;

    static LatencyStats from(long[] timings) {
        if (timings.length == 0) {
            throw new IllegalArgumentException("Array must not be empty");
        }

        long[] sortedTimings = timings.clone();
        Arrays.sort(sortedTimings);

        long min = sortedTimings[0];
        long max = sortedTimings[sortedTimings.length - 1];
        double average = Arrays.stream(sortedTimings).average().orElseThrow();
        long p50 = percentile(sortedTimings, P50);
        long p95 = percentile(sortedTimings, P95);
        long p99 = percentile(sortedTimings, P99);

        return new LatencyStats(min, max, average, p50, p95, p99);
    }

    private static long percentile(long[] sortedTimings, double percentile) {
        int index = (int) Math.ceil(sortedTimings.length * percentile) - 1;

        return sortedTimings[index];
    }
}
