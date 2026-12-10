package com.aidenholmes.backstock.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class EmailPolicyTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("normalizeEmailCases")
    void normalizesEmail(String email, String expected) {
        String normalized = EmailPolicy.normalize(email);

        assertThat(normalized).isEqualTo(expected);
    }

    @Test
    @ResourceLock(Resources.LOCALE)
    void normalizesEmailIndependentlyOfDefaultLocale() {
        Locale originalDefault = Locale.getDefault();
        Locale originalDisplay = Locale.getDefault(Locale.Category.DISPLAY);
        Locale originalFormat = Locale.getDefault(Locale.Category.FORMAT);

        try {
            Locale.setDefault(Locale.of("tr"));

            String normalized = EmailPolicy.normalize("IVAN@EXAMPLE.COM");

            assertThat(normalized).isEqualTo("ivan@example.com");
        } finally {
            Locale.setDefault(originalDefault);
            Locale.setDefault(Locale.Category.DISPLAY, originalDisplay);
            Locale.setDefault(Locale.Category.FORMAT, originalFormat);
        }
    }

    @Test
    void normalizationIsIdempotent() {
        String normalized = EmailPolicy.normalize("  User.Name+Shop@Example.COM  ");

        assertThat(EmailPolicy.normalize(normalized)).isEqualTo(normalized);
    }

    private static Stream<Arguments> normalizeEmailCases() {
        return Stream.of(
                Arguments.of("user@example.com", "user@example.com"),
                Arguments.of("User@Example.COM", "user@example.com"),
                Arguments.of("  user@example.com  ", "user@example.com"),
                Arguments.of("\u2003user@example.com\u2003", "user@example.com"),
                Arguments.of("  User.Name+Shop@Example.COM  ", "user.name+shop@example.com"),
                Arguments.of("", ""),
                Arguments.of("   ", ""),
                Arguments.of("\u0130@example.com", "i\u0307@example.com"));
    }
}
