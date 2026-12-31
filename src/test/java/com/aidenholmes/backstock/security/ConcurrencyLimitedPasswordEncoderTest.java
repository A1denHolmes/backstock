package com.aidenholmes.backstock.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class ConcurrencyLimitedPasswordEncoderTest {

    @Mock
    private PasswordEncoder mockEncoder;

    private ConcurrencyLimitedPasswordEncoder encoder;

    @Test
    void delegatesEncodingAndReleasesPermit() {
        setUpEncoder(1, Duration.ofMillis(500));

        when(mockEncoder.encode("password")).thenReturn("encoded");
        when(mockEncoder.encode("another-password")).thenReturn("another-hash");

        assertThat(encoder.encode("password")).isEqualTo("encoded");
        assertThat(encoder.encode("another-password")).isEqualTo("another-hash");

        verify(mockEncoder).encode("password");
        verify(mockEncoder).encode("another-password");
    }

    @Test
    void delegatesMatchingAndReleasesPermit() {
        setUpEncoder(1, Duration.ofMillis(500));

        when(mockEncoder.matches("password", "encoded")).thenReturn(true);
        when(mockEncoder.matches("wrong-password", "encoded")).thenReturn(false);
        when(mockEncoder.matches("another-password", "another-hash")).thenReturn(true);

        assertThat(encoder.matches("password", "encoded")).isTrue();
        assertThat(encoder.matches("wrong-password", "encoded")).isFalse();
        assertThat(encoder.matches("another-password", "another-hash")).isTrue();

        verify(mockEncoder).matches("password", "encoded");
        verify(mockEncoder).matches("wrong-password", "encoded");
        verify(mockEncoder).matches("another-password", "another-hash");
    }

    @Test
    void releasesPermitWhenEncodingFails() {
        setUpEncoder(1, Duration.ofMillis(500));

        IllegalArgumentException exception = new IllegalArgumentException("details");
        when(mockEncoder.encode("null")).thenThrow(exception);
        when(mockEncoder.encode("password")).thenReturn("encoded");

        assertThatThrownBy(() -> encoder.encode("null")).isSameAs(exception);
        assertThatCode(() -> encoder.encode("password")).doesNotThrowAnyException();
    }

    @Test
    void releasesPermitWhenMatchingFails() {
        setUpEncoder(1, Duration.ofMillis(500));

        IllegalArgumentException exception = new IllegalArgumentException("details");
        when(mockEncoder.matches("password", "invalid-hash")).thenThrow(exception);
        when(mockEncoder.matches("password", "encoded")).thenReturn(true);

        assertThatThrownBy(() -> encoder.matches("password", "invalid-hash")).isSameAs(exception);
        assertThatCode(() -> encoder.matches("password", "encoded")).doesNotThrowAnyException();
    }

    @Test
    void delegatesUpgradeEncodingWhileNoPermitsAvailable() {
        setUpEncoder(0, Duration.ofMillis(500));

        when(mockEncoder.upgradeEncoding("password")).thenReturn(true);

        assertThat(encoder.upgradeEncoding("password")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void encodeAndMatchesShareConcurrencyLimit(boolean encodeFirst) throws InterruptedException {
        setUpEncoder(1, Duration.ofMillis(100));

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        if (encodeFirst) {
            when(mockEncoder.encode("password")).thenAnswer(invocation -> {
                entered.countDown();
                assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
                return "encoded";
            });
        } else {
            when(mockEncoder.matches("password", "encoded")).thenAnswer(invocation -> {
                entered.countDown();
                assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
                return true;
            });
        }

        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?> first = encodeFirst
                    ? pool.submit(() -> encoder.encode("password"))
                    : pool.submit(() -> encoder.matches("password", "encoded"));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                ThrowableAssert.ThrowingCallable second =
                        encodeFirst ? () -> encoder.matches("password", "encoded") : () -> encoder.encode("password");

                assertThatThrownBy(second).isInstanceOf(PasswordHashingOverloadedException.class);

                assertThatThrownBy(second).isInstanceOf(PasswordHashingOverloadedException.class);
            } finally {
                release.countDown();
            }

            assertThatCode(() -> first.get(5, TimeUnit.SECONDS)).doesNotThrowAnyException();
        }
    }

    @Test
    void allowsConfiguredNumberOfConcurrentOperations()
            throws ExecutionException, InterruptedException, TimeoutException {
        setUpEncoder(2, Duration.ofMillis(100));

        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);

        when(mockEncoder.encode("password")).thenAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return "encoded";
        });

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> first = pool.submit(() -> encoder.encode("password"));
            Future<String> second = pool.submit(() -> encoder.encode("password"));

            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> encoder.encode("password"))
                        .isInstanceOf(PasswordHashingOverloadedException.class);
            } finally {
                release.countDown();
            }

            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("encoded");
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo("encoded");
        }
    }

    @Test
    @Timeout(5)
    void throwsOverloadedExceptionWhenAcquireTimeoutExpires() {
        setUpEncoder(0, Duration.ofMillis(100));

        long startTime = System.nanoTime();

        assertThatThrownBy(() -> encoder.encode("")).isInstanceOf(PasswordHashingOverloadedException.class);
        assertThat(System.nanoTime() - startTime).isGreaterThanOrEqualTo(TimeUnit.MILLISECONDS.toNanos(100));
        verifyNoInteractions(mockEncoder);
    }

    @Test
    void acquiresPermitWhenItBecomesAvailableBeforeTimeout()
            throws InterruptedException, ExecutionException, TimeoutException {
        setUpEncoder(1, Duration.ofSeconds(5));

        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        when(mockEncoder.encode("password")).thenAnswer(invocation -> {
            firstEntered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return "encoded";
        });
        when(mockEncoder.encode("another-password")).thenReturn("encoded");

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> first = pool.submit(() -> encoder.encode("password"));

            Future<String> second;
            try {
                assertThat(firstEntered.await(5, TimeUnit.SECONDS)).isTrue();
                second = pool.submit(() -> {
                    secondStarted.countDown();
                    return encoder.encode("another-password");
                });
                assertThat(secondStarted.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> second.get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            } finally {
                release.countDown();
            }

            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("encoded");
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo("encoded");
        }
    }

    @Test
    void restoresInterruptStatusWithoutReleasingUnacquiredPermit() {
        setUpEncoder(0, Duration.ofMillis(100));

        try {
            Thread.currentThread().interrupt();
            assertThatThrownBy(() -> encoder.encode("password"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasRootCauseInstanceOf(InterruptedException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
        assertThatThrownBy(() -> encoder.encode("password")).isInstanceOf(PasswordHashingOverloadedException.class);
        verifyNoInteractions(mockEncoder);
    }

    private void setUpEncoder(int permits, Duration acquireTimeout) {
        encoder = new ConcurrencyLimitedPasswordEncoder(
                mockEncoder, new PasswordHashingProperties(permits, acquireTimeout));
    }
}
