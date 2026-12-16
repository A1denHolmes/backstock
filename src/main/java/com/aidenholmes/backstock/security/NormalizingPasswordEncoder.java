package com.aidenholmes.backstock.security;

import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;

@RequiredArgsConstructor
class NormalizingPasswordEncoder implements PasswordEncoder {

    private final PasswordEncoder delegate;

    @Override
    public boolean matches(@Nullable CharSequence rawPassword, @Nullable String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || rawPassword.isEmpty() || encodedPassword.isEmpty()) {
            return false;
        }

        return delegate.matches(PasswordPolicy.normalizeCredentials(rawPassword), encodedPassword);
    }

    @Override
    public @Nullable String encode(@Nullable CharSequence rawPassword) {
        if (rawPassword == null) {
            return null;
        }

        return delegate.encode(PasswordPolicy.normalizeCredentials(rawPassword));
    }

    @Override
    public boolean upgradeEncoding(@Nullable String encodedPassword) {
        return delegate.upgradeEncoding(encodedPassword);
    }
}
