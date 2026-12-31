package com.aidenholmes.backstock.security;

import java.text.Normalizer;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PasswordPolicy {

    private static final int PASSWORD_MIN_LENGTH = 15;
    private static final int PASSWORD_MAX_LENGTH = 128;

    public static String normalizeNewPassword(@Nullable CharSequence password) {
        String normalized = normalize(password);

        int codePointCount = normalized.codePointCount(0, normalized.length());
        if (codePointCount < PASSWORD_MIN_LENGTH || codePointCount > PASSWORD_MAX_LENGTH) {
            throw new IllegalArgumentException("Password length must be in range from 15 to 128 code points");
        }

        return normalized;
    }

    public static String normalizeCredentials(@Nullable CharSequence password) {
        String normalized = normalize(password);

        int codePointCount = normalized.codePointCount(0, normalized.length());
        if (codePointCount < 1 || codePointCount > PASSWORD_MAX_LENGTH) {
            throw new IllegalArgumentException("Password length must be in range from 1 to 128 code points");
        }

        return normalized;
    }

    private static String normalize(@Nullable CharSequence password) {
        if (password == null) {
            throw new IllegalArgumentException("Password must not be null");
        }

        String passwordString = password.toString();

        boolean needLowSurrogate = false;
        for (int i = 0; i < passwordString.length(); i++) {
            char character = passwordString.charAt(i);

            if (needLowSurrogate) {
                if (Character.isLowSurrogate(character)) {
                    needLowSurrogate = false;
                } else {
                    throw unpairedSurrogate();
                }
            } else {
                if (Character.isHighSurrogate(character)) {
                    needLowSurrogate = true;
                } else if (Character.isLowSurrogate(character)) {
                    throw unpairedSurrogate();
                }
            }
        }
        if (needLowSurrogate) {
            throw unpairedSurrogate();
        }

        return Normalizer.normalize(passwordString, Normalizer.Form.NFC);
    }

    private static IllegalArgumentException unpairedSurrogate() {
        return new IllegalArgumentException("Password must not contain unpaired surrogates");
    }
}
