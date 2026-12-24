package com.aidenholmes.backstock.security;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;

public class PasswordHashingBenchmark {

    private static final double P50 = 0.50;
    private static final double P95 = 0.95;
    private static final double P99 = 0.99;
    private static final int INITIAL_CAPACITY = 1024;
    private static final double NANOS_PER_MILLISECOND = 1_000_000.0;
    private static final double NANOS_PER_SECOND = 1_000_000_000.0;
    private static final Duration WORKER_READY_TIMEOUT = Duration.ofSeconds(5);
    private static final String PASSWORD = "Password_password123";
    private static final String WRONG_PASSWORD = "Wrong_password321";

    static void main(String[] args) throws ExecutionException, InterruptedException {
        BenchmarkConfig config = BenchmarkConfig.parse(args);

        PasswordHashingProperties hashingProperties =
                new PasswordHashingProperties(config.permits(), config.acquireTimeout());
        PasswordEncoder encoder = new PasswordEncoderConfig().passwordEncoder(hashingProperties);

        Duration warmupDuration = config.warmupDuration();
        if (warmupDuration.isPositive()) {
            runBenchmark(encoder, warmupDuration, config.scenario(), config.workers());
        }
        BenchmarkResult result =
                runBenchmark(encoder, config.measurementDuration(), config.scenario(), config.workers());

        BenchmarkReport report = BenchmarkReport.from(config, result);

        switch (config.format()) {
            case TEXT -> printTextReport(report);
            case CSV -> printCsvReport(report);
            default -> throw new IllegalStateException("Unsupported output format");
        }
    }

    private static BenchmarkResult runBenchmark(
            PasswordEncoder encoder, Duration duration, Scenario scenario, int workers)
            throws InterruptedException, ExecutionException {
        CountDownLatch ready = new CountDownLatch(workers);
        CompletableFuture<Long> start = new CompletableFuture<>();

        List<Future<WorkerResult>> futures = new ArrayList<>(workers);

        BooleanSupplier operation = createOperation(encoder, scenario);

        try (ExecutorService pool = Executors.newFixedThreadPool(workers)) {
            try {
                for (int i = 0; i < workers; i++) {
                    futures.add(pool.submit(() -> runWorker(operation, duration, ready, start)));
                }

                if (!ready.await(WORKER_READY_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Workers failed to initialize");
                }

                start.complete(System.nanoTime());
            } finally {
                start.cancel(false);
            }

            int operations = 0;
            long elapsedNanos = 0L;
            long timeouts = 0L;

            List<WorkerResult> workerResults = new ArrayList<>(workers);
            for (Future<WorkerResult> future : futures) {
                WorkerResult workerResult = future.get();
                operations += workerResult.timings().length;
                elapsedNanos = Math.max(elapsedNanos, workerResult.elapsedNanos());
                timeouts += workerResult.timeouts();
                workerResults.add(workerResult);
            }

            long[] timings = new long[operations];
            int offset = 0;
            for (WorkerResult workerResult : workerResults) {
                long[] result = workerResult.timings();
                int length = result.length;
                System.arraycopy(result, 0, timings, offset, length);
                offset += length;
            }

            return new BenchmarkResult(timings, elapsedNanos, timeouts);
        }
    }

    private static WorkerResult runWorker(
            BooleanSupplier operation, Duration duration, CountDownLatch ready, CompletableFuture<Long> start)
            throws ExecutionException, InterruptedException {
        long[] timings = new long[INITIAL_CAPACITY];
        int size = 0;

        long timeouts = 0L;

        long durationNanos = duration.toNanos();

        ready.countDown();
        long benchmarkStart = start.get();
        long operationEnd = benchmarkStart;

        while (System.nanoTime() - benchmarkStart < durationNanos) {
            long operationStart = System.nanoTime();
            boolean successful;
            try {
                successful = operation.getAsBoolean();
            } catch (PasswordHashingOverloadedException e) {
                timeouts++;
                continue;
            } finally {
                operationEnd = System.nanoTime();
            }
            long operationElapsed = operationEnd - operationStart;

            if (!successful) {
                throw new IllegalStateException("Operation failed");
            }

            if (size == timings.length) {
                timings = Arrays.copyOf(timings, timings.length * 2);
            }
            timings[size] = operationElapsed;
            size++;
        }

        long elapsedNanos = operationEnd - benchmarkStart;

        return new WorkerResult(Arrays.copyOf(timings, size), elapsedNanos, timeouts);
    }

    private static LatencyStats calculateStats(long[] timings) {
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

    private static void printTextReport(BenchmarkReport report) {
        System.out.printf(Locale.ROOT, "=== %s ===%n%n", report.config().scenario());
        System.out.printf(Locale.ROOT, "Duration:     %.2f s%n", report.elapsedSeconds());
        System.out.printf(Locale.ROOT, "Attempts:     %d%n", report.attempts());
        System.out.printf(Locale.ROOT, "Successful:   %d%n", report.successful());
        System.out.printf(Locale.ROOT, "Timeouts:     %d%n", report.timeouts());
        if (report.timeoutRatePercent() != null) {
            System.out.printf(Locale.ROOT, "Timeout rate: %.2f%%%n", report.timeoutRatePercent());
        } else {
            System.out.println("Timeout rate: N/A");
        }
        if (report.throughput() != null) {
            System.out.printf(Locale.ROOT, "Throughput:   %.2f ops/s%n", report.throughput());
        } else {
            System.out.println("Throughput:   N/A");
        }
        System.out.println();

        if (report.latency() == null) {
            System.out.println("Latency (ms): N/A");
        } else {
            printLatencyStats(report.latency());
        }
        System.out.println();
    }

    private static void printCsvReport(BenchmarkReport report) {
        BenchmarkConfig config = report.config();
        String row = String.join(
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

        System.out.println(row);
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

    private static void printLatencyStats(LatencyStats stats) {
        System.out.println("Latency (ms):");
        System.out.printf(Locale.ROOT, "%-7s %-7s %-7s %-7s %-7s %s%n", "Min", "Avg", "Max", "P50", "P95", "P99");
        System.out.printf(
                Locale.ROOT,
                "%-7.2f %-7.2f %-7.2f %-7.2f %-7.2f %.2f%n",
                stats.min() / NANOS_PER_MILLISECOND,
                stats.average() / NANOS_PER_MILLISECOND,
                stats.max() / NANOS_PER_MILLISECOND,
                stats.p50() / NANOS_PER_MILLISECOND,
                stats.p95() / NANOS_PER_MILLISECOND,
                stats.p99() / NANOS_PER_MILLISECOND);
    }

    private static BooleanSupplier createOperation(PasswordEncoder encoder, Scenario scenario) {
        return switch (scenario) {
            case ENCODE ->
                () -> {
                    String encoded = encoder.encode(PASSWORD);
                    return encoded != null && !encoded.isEmpty();
                };
            case MATCH_VALID -> {
                String encoded = encoder.encode(PASSWORD);
                yield () -> encoder.matches(PASSWORD, encoded);
            }
            case MATCH_INVALID -> {
                String encoded = encoder.encode(PASSWORD);
                yield () -> !encoder.matches(WRONG_PASSWORD, encoded);
            }
        };
    }

    private record BenchmarkResult(long[] timings, long elapsedNanos, long timeouts) {}

    private record WorkerResult(long[] timings, long elapsedNanos, long timeouts) {}

    private record LatencyStats(long min, long max, double average, long p50, long p95, long p99) {}

    private record BenchmarkConfig(
            int permits,
            int workers,
            Duration warmupDuration,
            Duration measurementDuration,
            Duration acquireTimeout,
            Scenario scenario,
            OutputFormat format) {

        private static final int DEFAULT_PERMITS = 4;
        private static final int DEFAULT_WORKERS = 4;
        private static final int DEFAULT_WARMUP_SECONDS = 10;
        private static final int DEFAULT_MEASUREMENT_SECONDS = 30;
        private static final int DEFAULT_ACQUIRE_TIMEOUT_MILLIS = 500;
        private static final Scenario DEFAULT_SCENARIO = Scenario.ENCODE;
        private static final OutputFormat DEFAULT_FORMAT = OutputFormat.TEXT;

        private BenchmarkConfig {
            Objects.requireNonNull(warmupDuration);
            Objects.requireNonNull(measurementDuration);
            Objects.requireNonNull(acquireTimeout);
            Objects.requireNonNull(scenario);
            Objects.requireNonNull(format);

            if (permits <= 0) {
                throw new IllegalArgumentException("Permit count must be positive");
            }
            if (workers <= 0) {
                throw new IllegalArgumentException("Worker count must be positive");
            }
            if (warmupDuration.isNegative()) {
                throw new IllegalArgumentException("Warmup duration must not be negative");
            }
            if (!measurementDuration.isPositive()) {
                throw new IllegalArgumentException("Measurement duration must be positive");
            }
            if (!acquireTimeout.isPositive()) {
                throw new IllegalArgumentException("Acquire timeout must be positive");
            }
        }

        private static final Set<String> ALLOWED_ARGUMENTS = Set.of(
                "permits",
                "workers",
                "warmup-seconds",
                "measurement-seconds",
                "acquire-timeout-ms",
                "scenario",
                "format");

        private static BenchmarkConfig parse(String[] args) {
            Map<String, String> arguments = parseArguments(args);

            int permits = parseInt(arguments, "permits", DEFAULT_PERMITS);
            int workers = parseInt(arguments, "workers", DEFAULT_WORKERS);
            int warmupSeconds = parseInt(arguments, "warmup-seconds", DEFAULT_WARMUP_SECONDS);
            int measurementSeconds = parseInt(arguments, "measurement-seconds", DEFAULT_MEASUREMENT_SECONDS);
            int acquireTimeoutMillis = parseInt(arguments, "acquire-timeout-ms", DEFAULT_ACQUIRE_TIMEOUT_MILLIS);
            Scenario scenario = parseEnum(arguments, "scenario", DEFAULT_SCENARIO);
            OutputFormat format = parseEnum(arguments, "format", DEFAULT_FORMAT);

            return new BenchmarkConfig(
                    permits,
                    workers,
                    Duration.ofSeconds(warmupSeconds),
                    Duration.ofSeconds(measurementSeconds),
                    Duration.ofMillis(acquireTimeoutMillis),
                    scenario,
                    format);
        }

        private static Map<String, String> parseArguments(String[] args) {
            Map<String, String> arguments = new HashMap<>(args.length);

            for (String argument : args) {
                if (!argument.startsWith("--")) {
                    throw new IllegalArgumentException("Invalid argument format: " + argument);
                }

                String[] parts = argument.substring(2).split("=", 2);
                if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                    throw new IllegalArgumentException("Invalid argument format: " + argument);
                }

                String key = parts[0];
                String value = parts[1];

                if (!ALLOWED_ARGUMENTS.contains(key)) {
                    throw new IllegalArgumentException("Unknown argument: " + key);
                }

                if (arguments.putIfAbsent(key, value) != null) {
                    throw new IllegalArgumentException("Duplicate argument: " + key);
                }
            }

            return arguments;
        }

        private static int parseInt(Map<String, String> arguments, String key, int defaultValue) {
            String value = arguments.get(key);
            if (value == null) {
                return defaultValue;
            }

            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid integer value for --" + key + ": " + value, e);
            }
        }

        private static <E extends Enum<E>> E parseEnum(Map<String, String> arguments, String key, E defaultValue) {
            Class<E> enumClass = defaultValue.getDeclaringClass();

            String value = arguments.get(key);
            if (value == null) {
                return defaultValue;
            }

            try {
                return Enum.valueOf(enumClass, value);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Value of --" + key + " must be in " + Arrays.toString(enumClass.getEnumConstants()), e);
            }
        }
    }

    private record BenchmarkReport(
            BenchmarkConfig config,
            double elapsedSeconds,
            long attempts,
            long successful,
            long timeouts,
            @Nullable Double timeoutRatePercent,
            @Nullable Double throughput,
            @Nullable LatencyStats latency) {

        @SuppressWarnings("checkstyle:MagicNumber")
        private static BenchmarkReport from(BenchmarkConfig config, BenchmarkResult result) {
            double elapsedSeconds = result.elapsedNanos() / NANOS_PER_SECOND;
            long successful = result.timings().length;
            long timeouts = result.timeouts();
            long attempts = successful + timeouts;
            Double timeoutRatePercent = attempts != 0 ? 100.0 * timeouts / attempts : null;
            Double throughput = elapsedSeconds != 0 ? successful / elapsedSeconds : null;
            LatencyStats latency = successful != 0 ? calculateStats(result.timings()) : null;

            return new BenchmarkReport(
                    config, elapsedSeconds, attempts, successful, timeouts, timeoutRatePercent, throughput, latency);
        }
    }

    private enum Scenario {
        ENCODE,
        MATCH_VALID,
        MATCH_INVALID
    }

    private enum OutputFormat {
        TEXT,
        CSV
    }
}
