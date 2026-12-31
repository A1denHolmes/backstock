package com.aidenholmes.backstock.security;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.OperatingSystemMXBean;
import java.util.List;
import java.util.function.ToLongFunction;
import org.jspecify.annotations.Nullable;

record JvmSnapshot(
        @Nullable Long processCpuNanos,
        long heapUsedBytes,
        long heapCommittedBytes,
        @Nullable Long gcCollectionCount,
        @Nullable Long gcCollectionTimeMillis) {

    static JvmSnapshot capture() {
        Long processCpuNanos = readProcessCpuNanos();

        MemoryMXBean memoryBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage memoryUsage = memoryBean.getHeapMemoryUsage();
        long heapUsedBytes = memoryUsage.getUsed();
        long heapCommittedBytes = memoryUsage.getCommitted();

        List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
        Long gcCollectionCount = sumGcMetric(collectors, GarbageCollectorMXBean::getCollectionCount);
        Long gcCollectionTimeMillis = sumGcMetric(collectors, GarbageCollectorMXBean::getCollectionTime);

        return new JvmSnapshot(
                processCpuNanos, heapUsedBytes, heapCommittedBytes, gcCollectionCount, gcCollectionTimeMillis);
    }

    private static @Nullable Long readProcessCpuNanos() {
        OperatingSystemMXBean bean = ManagementFactory.getOperatingSystemMXBean();
        if (!(bean instanceof com.sun.management.OperatingSystemMXBean osBean)) {
            return null;
        }

        long cpuNanos = osBean.getProcessCpuTime();

        return cpuNanos >= 0 ? cpuNanos : null;
    }

    private static @Nullable Long sumGcMetric(
            List<GarbageCollectorMXBean> collectors, ToLongFunction<GarbageCollectorMXBean> metric) {
        long sum = 0L;

        for (GarbageCollectorMXBean gc : collectors) {
            long value = metric.applyAsLong(gc);
            if (value < 0) {
                return null;
            }
            sum += value;
        }

        return sum;
    }
}
