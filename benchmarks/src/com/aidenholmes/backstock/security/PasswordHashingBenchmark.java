package com.aidenholmes.backstock.security;

import com.aidenholmes.backstock.security.BenchmarkConfig.Scenario;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.springframework.security.crypto.password.PasswordEncoder;

public class PasswordHashingBenchmark {

    private static final int INITIAL_CAPACITY = 1024;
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
        BenchmarkRun run = runBenchmark(encoder, config.measurementDuration(), config.scenario(), config.workers());

        BenchmarkReport report = BenchmarkReport.from(config, run);

        System.out.println(BenchmarkReportFormatter.format(report));
    }

    private static BenchmarkRun runBenchmark(PasswordEncoder encoder, Duration duration, Scenario scenario, int workers)
            throws InterruptedException, ExecutionException {
        CountDownLatch ready = new CountDownLatch(workers);
        CompletableFuture<Long> start = new CompletableFuture<>();

        List<Future<BenchmarkResult>> futures = new ArrayList<>(workers);

        BooleanSupplier operation = createOperation(encoder, scenario);

        try (ExecutorService pool = Executors.newFixedThreadPool(workers)) {
            JvmSnapshot before;
            try {
                for (int i = 0; i < workers; i++) {
                    futures.add(pool.submit(() -> runWorker(operation, duration, ready, start)));
                }

                if (!ready.await(WORKER_READY_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Workers failed to initialize");
                }

                before = JvmSnapshot.capture();
                start.complete(System.nanoTime());
            } finally {
                start.cancel(false);
            }

            List<BenchmarkResult> workerResults = new ArrayList<>(workers);
            for (Future<BenchmarkResult> future : futures) {
                workerResults.add(future.get());
            }
            JvmSnapshot after = JvmSnapshot.capture();
            BenchmarkResult mergedResults = BenchmarkResult.merge(workerResults);
            return new BenchmarkRun(mergedResults, before, after);
        }
    }

    private static BenchmarkResult runWorker(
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

        return new BenchmarkResult(Arrays.copyOf(timings, size), elapsedNanos, timeouts);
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
}
