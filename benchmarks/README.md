# Password hashing benchmark

The benchmark runs the application's password encoder with Argon2id (19 MiB,
two iterations, parallelism one), NFC normalization and a shared fair semaphore.
It excludes HTTP, Spring context startup and database access.

## Run

Use Bash on Linux or WSL with Git, JDK 25, GNU time at `/usr/bin/time`,
`lscpu` and Python 3.12 or later. Run from the repository root on an idle
machine. Run only one benchmark at a time.

```bash
set -euo pipefail
out=$(mktemp -d)
echo "$out"
./benchmarks/run.sh full >"$out/full.csv" 2>"$out/environment.log"
python3 -B benchmarks/summarize.py <"$out/full.csv"
```

Use `smoke` for a quick wiring check. The full run takes about 35 minutes
and includes three modes that can also run individually.

| Mode | Workload | Runs |
| --- | --- | ---: |
| `single` | One worker encoding or matching a correct or incorrect password | 9 |
| `scaling` | Correct matches with workers and permits both set to 1, 2, 4, 6, 8 or 12 | 18 |
| `overload` | 12 workers, 4 or 6 permits, waits of 50, 100, 250 or 500 ms | 24 |

Each configuration runs three times in a rotated order. Each run starts a new
JVM with a fixed 512 MiB heap, warms up for 10 seconds and measures for 30
seconds. Workers immediately start the next operation after success or timeout.
This closed-loop workload limits concurrency and cannot predict an HTTP arrival rate.
The single and scaling modes share the one-worker correct match, so the combined
summary groups six runs for that configuration.

Throughput counts completed operations per elapsed second. Latencies include
permit acquisition and hashing for completed operations only. The timeout
limits the wait for a permit. The summary reports medians of run metrics,
including each run's P95. Check raw timeout counts too, since a median of zero
can hide failures. RSS is the maximum process footprint across runs, including
warmup. CPU cores are process CPU seconds divided by elapsed seconds and
include JVM work such as GC.

## Local measurements

Measured on commit `45b5472` under Ubuntu on WSL2, Intel Core i5-10400F
(6 cores, 12 logical processors), 31.27 GiB visible RAM, Temurin 25.0.4 and G1.
Single-worker median throughput was 26.99 encodes/s, 26.88 correct matches/s
and 26.71 incorrect matches/s in the single mode.

| Permits | Matches/s | P95 ms | CPU cores | Peak RSS MiB | GC ms |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1 | 26.62 | 45.41 | 0.98 | 438.53 | 143 |
| 2 | 45.87 | 52.52 | 1.99 | 481.01 | 500 |
| 4 | 63.52 | 76.28 | 4.38 | 607.89 | 3265 |
| 6 | 61.75 | 113.59 | 6.59 | 613.49 | 7002 |
| 8 | 63.56 | 150.43 | 8.07 | 617.65 | 7836 |
| 12 | 59.96 | 270.95 | 9.49 | 619.99 | 10289 |

Four permits reached the throughput plateau. Eight gained 0.04 matches/s
while nearly doubling P95 latency. Six used more CPU and more than twice
the GC time of four without improving throughput.

### Overload and bursts

The table shows total timeouts over attempts across three sustained runs,
median P95 for completed matches and timeouts in 20 bursts of 12 simultaneous
matches. The separate burst probe used a barrier, 10 warmup bursts and a
100 ms pause after each completed burst. The 1000 ms comparison used the same
sustained workload with a longer permit wait. Both supplemental checks ran
outside `run.sh full`. Three runs at four permits (100, 250 and 500 ms)
were repeated in isolation after a second benchmark overlapped the series.

| Permits | Wait ms | Sustained timeouts | P95 ms | Burst timeouts |
| ---: | ---: | ---: | ---: | ---: |
| 4 | 50 | 9445/15126 | 125.49 | 144/240 |
| 4 | 100 | 2230/8174 | 168.92 | 79/240 |
| 4 | 250 | 10/5642 | 212.16 | 0/240 |
| 4 | 500 | 0/5450 | 222.94 | 0/240 |
| 4 | 1000 | 0/5743 | 233.94 | 0/240 |
| 6 | 50 | 6485/11530 | 182.51 | 120/240 |
| 6 | 100 | 1023/6458 | 211.16 | 24/240 |
| 6 | 250 | 0/5525 | 217.89 | 0/240 |
| 6 | 500 | 0/5419 | 227.38 | 0/240 |
| 6 | 1000 | 0/5795 | 207.48 | 0/240 |

Keep **4 permits and a 500 ms acquisition timeout** on this machine.
At four permits, 250 ms lost some requests under sustained contention.
500 ms handled all observed attempts and 1000 ms offered no further reduction
in timeouts. A 500 ms wait still leaves hashing time outside that budget.
Recheck with the deployed CPU and memory limits, the rest of the application
running and again when enabling virtual threads.
