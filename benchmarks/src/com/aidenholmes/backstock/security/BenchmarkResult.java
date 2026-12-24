package com.aidenholmes.backstock.security;

import java.util.List;

record BenchmarkResult(long[] timings, long elapsedNanos, long timeouts) {
    static BenchmarkResult merge(List<BenchmarkResult> results) {
        int operations = 0;
        long elapsedNanos = 0L;
        long timeouts = 0L;
        for (BenchmarkResult workerResult : results) {
            operations = Math.addExact(operations, workerResult.timings().length);
            elapsedNanos = Math.max(elapsedNanos, workerResult.elapsedNanos());
            timeouts += workerResult.timeouts();
        }
        long[] timings = new long[operations];
        int offset = 0;
        for (BenchmarkResult workerResult : results) {
            long[] result = workerResult.timings();
            int length = result.length;
            System.arraycopy(result, 0, timings, offset, length);
            offset += length;
        }

        return new BenchmarkResult(timings, elapsedNanos, timeouts);
    }
}
