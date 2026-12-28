#!/usr/bin/env bash

set -euo pipefail

scenarios=(
    "ENCODE"
    "MATCH_VALID"
    "MATCH_INVALID"
)

run_benchmark() {
    local scenario=$1
    local workers=$2
    local permits=$3
    local acquire_timeout_ms=$4

    echo "[$((++current))/${total}] $scenario workers=$workers permits=$permits timeout=${acquire_timeout_ms}ms" >&2

    java "${java_options[@]}" \
        "$main_class" \
        "--scenario=$scenario" \
        "--workers=$workers" \
        "--permits=$permits" \
        "--acquire-timeout-ms=$acquire_timeout_ms" \
        "--warmup-seconds=$5" \
        "--measurement-seconds=$6" \
        "--format=CSV"
}

run_smoke() {
    local workers=1
    local permits=1
    local acquire_timeout_ms=500
    local warmup_seconds=0
    local measurement_seconds=1

    local scenario
    for scenario in "${scenarios[@]}"; do
        run_benchmark "$scenario" "$workers" "$permits" "$acquire_timeout_ms" "$warmup_seconds" "$measurement_seconds"
    done
}

run_rotated() {
    local rounds=$1
    local callback="$2"
    shift 2
    local items=("$@")

    local n="${#items[@]}"
    local i round index

    for ((round = 0; round < rounds; round++)); do
        for ((i = 0; i < n; i++)); do
            index=$(((round + i) % n))
            "$callback" "${items[index]}"
        done
    done
}

run_single_scenario() {
    local workers=1
    local permits=1
    local acquire_timeout_ms=500
    local warmup_seconds=10
    local measurement_seconds=30
    local scenario="$1"

    run_benchmark "$scenario" "$workers" "$permits" "$acquire_timeout_ms" "$warmup_seconds" "$measurement_seconds"
}

run_single() {
    run_rotated 3 run_single_scenario "${scenarios[@]}"
}

run_scaling_level() {
    local workers=$1
    local permits=$1
    local acquire_timeout_ms=500
    local warmup_seconds=10
    local measurement_seconds=30
    local scenario="MATCH_VALID"

    run_benchmark "$scenario" "$workers" "$permits" "$acquire_timeout_ms" "$warmup_seconds" "$measurement_seconds"
}

run_scaling() {
    local levels=(
        1 2 4 6 8 12
    )

    run_rotated 3 run_scaling_level "${levels[@]}"
}

run_overload_configuration() {
    local configuration="$1"

    local workers=12
    local permits=${configuration%%:*}
    local acquire_timeout_ms=${configuration##*:}
    local warmup_seconds=10
    local measurement_seconds=30
    local scenario="MATCH_VALID"

    run_benchmark "$scenario" "$workers" "$permits" "$acquire_timeout_ms" "$warmup_seconds" "$measurement_seconds"
}

run_overload() {
    local permit_levels=(4 6)
    local timeouts=(50 100 250 500)
    local configurations=()

    local permits timeout

    for permits in "${permit_levels[@]}"; do
        for timeout in "${timeouts[@]}"; do
            configurations+=("${permits}:${timeout}")
        done
    done

    run_rotated 3 run_overload_configuration "${configurations[@]}"
}

run_full() {
    run_single
    run_scaling
    run_overload
}

count_runs() {
    local count=0

    run_benchmark() {
        ((++count))
    }

    "run_${mode}"

    echo "$count"
}

if (($# != 1)); then
    echo "Usage: ./benchmarks/run.sh {smoke|single|scaling|overload|full}" >&2
    exit 2
fi
mode=$1

case "$mode" in
smoke | single | scaling | overload | full)
    :
    ;;
*)
    echo "Invalid mode" >&2
    exit 2
    ;;
esac

project_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$project_root"

echo "Building benchmark..." >&2

./mvnw -B -q -Pbenchmarks \
    test-compile \
    dependency:build-classpath \
    -DincludeScope=test \
    -Dmdep.outputFile=target/benchmark-classpath.txt >&2
dependencies="$(<target/benchmark-classpath.txt)"

classpath="target/test-classes:target/classes:$dependencies"
main_class="com.aidenholmes.backstock.security.PasswordHashingBenchmark"

java_options=(
    "-Xms512m"
    "-Xmx512m"
    "-cp"
    "$classpath"
)

total=$(count_runs)
current=0

echo "scenario,permits,workers,acquire_timeout_ms,warmup_seconds,measurement_seconds,elapsed_seconds,attempts,successful,timeouts,timeout_rate_percent,throughput_ops_per_sec,min_ms,avg_ms,max_ms,p50_ms,p95_ms,p99_ms"

"run_${mode}"

echo "Benchmark completed." >&2
