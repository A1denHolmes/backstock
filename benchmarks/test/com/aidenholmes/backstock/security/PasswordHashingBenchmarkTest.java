package com.aidenholmes.backstock.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aidenholmes.backstock.security.BenchmarkConfig.OutputFormat;
import com.aidenholmes.backstock.security.BenchmarkConfig.Scenario;
import java.time.Duration;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("checkstyle:MagicNumber")
class PasswordHashingBenchmarkTest {
    private static final BenchmarkConfig DEFAULTS = BenchmarkConfig.parse(new String[0]);

    @Test
    void defaultsSelectTextAndEncode() {
        assertThat(DEFAULTS)
                .isEqualTo(new BenchmarkConfig(
                        4,
                        4,
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(30),
                        Duration.ofMillis(500),
                        Scenario.ENCODE,
                        OutputFormat.TEXT));
    }

    @Test
    void acceptsMinimumValidArguments() {
        String[] args = {
            "--permits=1", "--workers=1", "--warmup-seconds=0", "--measurement-seconds=1", "--acquire-timeout-ms=1"
        };

        BenchmarkConfig config = BenchmarkConfig.parse(args);

        assertThat(config)
                .isEqualTo(new BenchmarkConfig(
                        1,
                        1,
                        Duration.ZERO,
                        Duration.ofSeconds(1),
                        Duration.ofMillis(1),
                        Scenario.ENCODE,
                        OutputFormat.TEXT));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "workers=4",
                "--workers",
                "--workers= ",
                "--unknown=1",
                "--permits=0",
                "--workers=0",
                "--workers=-1",
                "--warmup-seconds=-1",
                "--measurement-seconds=0",
                "--acquire-timeout-ms=0"
            })
    void rejectsMalformedOrOutOfRangeArguments(String argument) {
        assertThatThrownBy(() -> BenchmarkConfig.parse(new String[] {argument}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsEvenIdenticalDuplicates() {
        assertThatThrownBy(() -> BenchmarkConfig.parse(new String[] {"--workers=2", "--workers=2"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("workers");
    }

    @Test
    void integerOverflowIdentifiesArgumentAndPreservesCause() {
        assertThatThrownBy(() -> BenchmarkConfig.parse(new String[] {"--workers=2147483648"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--workers")
                .hasCauseInstanceOf(NumberFormatException.class);
    }

    @ParameterizedTest
    @CsvSource({"--format=ENCODE, --format, CSV", "--scenario=CSV, --scenario, MATCH_VALID"})
    void enumErrorsListChoicesForTheRightArgument(String argument, String key, String choice) {
        assertThatThrownBy(() -> BenchmarkConfig.parse(new String[] {argument}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(key)
                .hasMessageContaining(choice)
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"1,1,1,1", "20,10,19,20", "21,11,20,21", "100,50,95,99", "101,51,96,100"})
    void usesNearestRankWithoutMutatingSamples(int count, long p50, long p95, long p99) {
        long[] samples = LongStream.range(0, count).map(i -> count - i).toArray();
        long[] original = samples.clone();

        assertThat(LatencyStats.from(samples)).isEqualTo(new LatencyStats(1, count, (count + 1) / 2.0, p50, p95, p99));
        assertThat(samples).containsExactly(original);
    }

    @Test
    void combinesUnequalSamplesAndIncludesTimeOfWorkerWithOnlyTimeouts() {
        BenchmarkResult result = BenchmarkResult.merge(List.of(
                new BenchmarkResult(new long[] {10, 20}, 1_000_000_000L, 1),
                new BenchmarkResult(new long[0], 2_000_000_000L, 3),
                new BenchmarkResult(new long[] {30}, 1_500_000_000L, 1)));

        BenchmarkReport report = BenchmarkReport.from(DEFAULTS, benchmarkRun(result));

        assertThat(result.timings()).containsExactly(10, 20, 30);
        assertThat(report.elapsedSeconds()).isEqualTo(2.0);
        assertThat(report.attempts()).isEqualTo(8);
        assertThat(report.successful()).isEqualTo(3);
        assertThat(report.timeouts()).isEqualTo(5);
        assertThat(report.timeoutRatePercent()).isEqualTo(62.5);
        assertThat(report.throughput()).isEqualTo(1.5);
        assertThat(report.latency()).isEqualTo(new LatencyStats(10, 30, 20.0, 20, 30, 30));
    }

    @Test
    void reportUsesCounterDeltasAndConvertsCpuAndHeapUnits() {
        BenchmarkResult result = new BenchmarkResult(new long[] {1_000_000}, 2_000_000_000L, 0);
        JvmSnapshot before = new JvmSnapshot(1_000_000_000L, 1_572_864, 2_097_152, 4L, 17L);
        JvmSnapshot after = new JvmSnapshot(3_500_000_000L, 524_288, 4_194_304, 7L, 29L);

        BenchmarkReport report = BenchmarkReport.from(DEFAULTS, new BenchmarkRun(result, before, after));

        assertThat(report.jvmMetrics()).isEqualTo(new JvmMetrics(2.5, 1.25, 1.5, 0.5, 4.0, 3L, 12L));
    }

    @Test
    void unavailableAndDecreasingCountersLeaveOtherMetricsIntact() {
        BenchmarkResult result = new BenchmarkResult(new long[0], 1_000_000_000L, 1);
        JvmSnapshot before = new JvmSnapshot(100L, 0, 0, 4L, 10L);
        JvmSnapshot after = new JvmSnapshot(null, 0, 0, 3L, 15L);

        JvmMetrics metrics = JvmMetrics.from(new BenchmarkRun(result, before, after));

        assertThat(metrics.cpuSeconds()).isNull();
        assertThat(metrics.averageCpuCores()).isNull();
        assertThat(metrics.gcCollectionCount()).isNull();
        assertThat(metrics.gcCollectionTimeMillis()).isEqualTo(5L);
    }

    @Test
    void zeroElapsedTimePreservesCpuSecondsButLeavesAverageCpuCoresUndefined() {
        BenchmarkResult result = new BenchmarkResult(new long[0], 0L, 0);
        JvmSnapshot before = new JvmSnapshot(0L, 0, 0, 0L, null);
        JvmSnapshot after = new JvmSnapshot(500_000_000L, 0, 0, 0L, 5L);

        JvmMetrics metrics = JvmMetrics.from(new BenchmarkRun(result, before, after));

        assertThat(metrics.cpuSeconds()).isEqualTo(0.5);
        assertThat(metrics.averageCpuCores()).isNull();
        assertThat(metrics.gcCollectionCount()).isZero();
        assertThat(metrics.gcCollectionTimeMillis()).isNull();
    }

    @Test
    void csvUsesConfiguredUnitsColumnOrderAndDecimalPoint() {
        BenchmarkConfig config = BenchmarkConfig.parse(new String[] {
            "--format=CSV",
            "--workers=12",
            "--permits=2",
            "--measurement-seconds=3",
            "--scenario=MATCH_INVALID",
            "--warmup-seconds=0",
            "--acquire-timeout-ms=50"
        });
        long[] samples =
                LongStream.rangeClosed(1, 100).map(ms -> ms * 1_000_000L).toArray();
        samples[samples.length - 1] = 200_000_000L;
        BenchmarkResult result = new BenchmarkResult(samples, 3_250_000_000L, 1);

        JvmSnapshot before = new JvmSnapshot(1_000_000_000L, 1_835_008, 2_097_152, 4L, 17L);
        JvmSnapshot after = new JvmSnapshot(5_875_000_000L, 524_288, 4_194_304, 7L, 29L);

        String row =
                BenchmarkReportFormatter.format(BenchmarkReport.from(config, new BenchmarkRun(result, before, after)));

        assertThat(row)
                .isEqualTo("MATCH_INVALID,2,12,50,0,3,3.25,101,100,1,0.99,30.77,1.00,51.50,200.00,50.00,95.00,99.00"
                        + ",4.88,1.50,1.75,0.50,4.00,3,12");
    }

    @Test
    void allTimeoutsLeaveSixEmptyLatencyFieldsAndZeroThroughput() {
        BenchmarkConfig config = BenchmarkConfig.parse(new String[] {"--format=CSV"});

        BenchmarkResult result = new BenchmarkResult(new long[0], 1_000_000_000L, 5);
        JvmSnapshot before = new JvmSnapshot(0L, 0, 0, 0L, 0L);
        JvmSnapshot after = new JvmSnapshot(250_000_000L, 0, 0, 3L, 11L);
        BenchmarkRun run = new BenchmarkRun(result, before, after);

        BenchmarkReport report = BenchmarkReport.from(config, run);

        assertThat(report.latency()).isNull();
        assertThat(BenchmarkReportFormatter.format(report).split(",", -1))
                .hasSize(25)
                .endsWith("100.00", "0.00", "", "", "", "", "", "", "0.25", "0.25", "0.00", "0.00", "0.00", "3", "11");
        assertThat(BenchmarkReportFormatter.format(BenchmarkReport.from(DEFAULTS, run)))
                .contains("Latency (ms): N/A", "JVM metrics", "CPU time:        0.25 s", "GC time:         11 ms");
    }

    @Test
    void noAttemptsAndNoElapsedTimeLeaveRatesUndefined() {
        BenchmarkRun empty = benchmarkRun(new BenchmarkResult(new long[0], 0L, 0));

        BenchmarkReport report = BenchmarkReport.from(DEFAULTS, empty);

        assertThat(report.timeoutRatePercent()).isNull();
        assertThat(report.throughput()).isNull();
        assertThat(report.jvmMetrics().cpuSeconds()).isZero();
        assertThat(report.jvmMetrics().averageCpuCores()).isNull();
        assertThat(BenchmarkReportFormatter.format(report))
                .contains("Timeout rate: N/A", "Throughput:   N/A", "Latency (ms): N/A");

        BenchmarkConfig csv = BenchmarkConfig.parse(new String[] {"--format=CSV"});
        assertThat(BenchmarkReportFormatter.format(BenchmarkReport.from(csv, empty))
                        .split(",", -1))
                .hasSize(25)
                .endsWith("0", "0", "0", "", "", "", "", "", "", "", "", "0.00", "", "0.00", "0.00", "0.00", "0", "0");
    }

    @Test
    void missingJvmCountersLeaveCsvFieldsEmptyAndHeapVisible() {
        BenchmarkConfig csv = BenchmarkConfig.parse(new String[] {"--format=CSV"});
        BenchmarkResult result = new BenchmarkResult(new long[] {1_000_000}, 1_000_000_000L, 0);
        JvmSnapshot snapshot = new JvmSnapshot(null, 524_288, 2_097_152, null, null);
        BenchmarkRun run = new BenchmarkRun(result, snapshot, snapshot);

        String row = BenchmarkReportFormatter.format(BenchmarkReport.from(csv, run));
        String text = BenchmarkReportFormatter.format(BenchmarkReport.from(DEFAULTS, run));

        assertThat(row.split(",", -1)).hasSize(25).endsWith("", "", "0.50", "0.50", "2.00", "", "");
        assertThat(text)
                .contains(
                        "CPU time:        N/A",
                        "Avg CPU cores:   N/A",
                        "Heap before:     0.50 MiB",
                        "Heap after:      0.50 MiB",
                        "Heap committed:  2.00 MiB",
                        "GC collections:  N/A",
                        "GC time:         N/A");
    }

    @Test
    void successfulAttemptWithoutTimeoutsShowsZeroPercent() {
        BenchmarkReport report = BenchmarkReport.from(
                DEFAULTS, benchmarkRun(new BenchmarkResult(new long[] {1_000_000}, 1_000_000_000L, 0)));

        assertThat(BenchmarkReportFormatter.format(report))
                .contains("=== ENCODE ===", "Timeout rate: 0.00%", "1.00 ops/s")
                .contains("Latency (ms):" + System.lineSeparator() + "Min");
    }

    private static BenchmarkRun benchmarkRun(BenchmarkResult result) {
        JvmSnapshot snapshot = new JvmSnapshot(0L, 0, 0, 0L, 0L);
        return new BenchmarkRun(result, snapshot, snapshot);
    }
}
