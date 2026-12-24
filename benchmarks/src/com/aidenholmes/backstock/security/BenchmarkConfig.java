package com.aidenholmes.backstock.security;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

record BenchmarkConfig(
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

    BenchmarkConfig {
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
            "permits", "workers", "warmup-seconds", "measurement-seconds", "acquire-timeout-ms", "scenario", "format");

    static BenchmarkConfig parse(String[] args) {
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

    enum Scenario {
        ENCODE,
        MATCH_VALID,
        MATCH_INVALID
    }

    enum OutputFormat {
        TEXT,
        CSV
    }
}
