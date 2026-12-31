package com.aidenholmes.backstock.security;

record BenchmarkRun(BenchmarkResult result, JvmSnapshot before, JvmSnapshot after) {}
