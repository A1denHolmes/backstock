package com.aidenholmes.backstock.security;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;

class ConcurrencyLimitedPasswordEncoder implements PasswordEncoder {

    private final PasswordEncoder delegate;

    private final Semaphore semaphore;

    private final Duration acquireTimeout;

    ConcurrencyLimitedPasswordEncoder(PasswordEncoder delegate, PasswordHashingProperties properties) {
        this.delegate = delegate;
        this.acquireTimeout = properties.acquireTimeout();
        this.semaphore = new Semaphore(properties.permits(), true);
    }

    @Override
    public boolean upgradeEncoding(@Nullable String encodedPassword) {
        return delegate.upgradeEncoding(encodedPassword);
    }

    @Override
    public boolean matches(@Nullable CharSequence rawPassword, @Nullable String encodedPassword) {
        acquirePermit();
        try {
            return delegate.matches(rawPassword, encodedPassword);
        } finally {
            semaphore.release();
        }
    }

    @Override
    public @Nullable String encode(@Nullable CharSequence rawPassword) {
        acquirePermit();
        try {
            return delegate.encode(rawPassword);
        } finally {
            semaphore.release();
        }
    }

    private void acquirePermit() {
        try {
            if (!semaphore.tryAcquire(acquireTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new PasswordHashingOverloadedException();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
