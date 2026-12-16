package com.aidenholmes.backstock.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordPolicyTest {

    @ParameterizedTest
    @ValueSource(ints = {15, 16, 127, 128})
    void acceptsNewPasswordWithinLengthLimits(int length) {
        String password = "a".repeat(length);

        assertThat(PasswordPolicy.normalizeNewPassword(password)).isEqualTo(password);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 14, 129})
    void rejectsNewPasswordOutsideLengthLimits(int length) {
        assertThatThrownBy(() -> PasswordPolicy.normalizeNewPassword("a".repeat(length)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 14, 127, 128})
    void acceptsCredentialsWithinLengthLimits(int length) {
        String password = "a".repeat(length);

        assertThat(PasswordPolicy.normalizeCredentials(password)).isEqualTo(password);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 129})
    void rejectsCredentialsOutsideLengthLimits(int length) {
        assertThatThrownBy(() -> PasswordPolicy.normalizeCredentials("a".repeat(length)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {15, 128})
    void acceptsSupplementaryCharactersInNewPassword(int length) {
        String password = "\uD83D\uDE00".repeat(length);

        assertThat(PasswordPolicy.normalizeNewPassword(password)).isEqualTo(password);
    }

    @ParameterizedTest
    @ValueSource(ints = {14, 129})
    void rejectsNewPasswordWithInvalidSupplementaryCharacterCount(int length) {
        assertThatThrownBy(() -> PasswordPolicy.normalizeNewPassword("\uD83D\uDE00".repeat(length)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 128})
    void acceptsSupplementaryCharactersInCredentials(int length) {
        String password = "\uD83D\uDE00".repeat(length);

        assertThat(PasswordPolicy.normalizeCredentials(password)).isEqualTo(password);
    }

    @Test
    void rejectsCredentialsWithTooManySupplementaryCharacters() {
        assertThatThrownBy(() -> PasswordPolicy.normalizeCredentials("\uD83D\uDE00".repeat(129)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizesCanonicallyEquivalentPasswords() {
        String decomposed = "e\u0301".repeat(15);
        String composed = "\u00E9".repeat(15);

        assertThat(PasswordPolicy.normalizeNewPassword(decomposed)).isEqualTo(composed);
        assertThat(PasswordPolicy.normalizeNewPassword(composed)).isEqualTo(composed);
        assertThat(PasswordPolicy.normalizeCredentials(decomposed)).isEqualTo(composed);
        assertThat(PasswordPolicy.normalizeCredentials(composed)).isEqualTo(composed);
    }

    @Test
    void checksMinimumLengthAfterNormalization() {
        assertThatThrownBy(() -> PasswordPolicy.normalizeNewPassword("e\u0301".repeat(14)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void checksMaximumLengthAfterNormalization() {
        String decomposed = "e\u0301".repeat(128);
        String composed = "\u00E9".repeat(128);

        assertThat(PasswordPolicy.normalizeNewPassword(decomposed)).isEqualTo(composed);
        assertThat(PasswordPolicy.normalizeCredentials(decomposed)).isEqualTo(composed);
    }

    @Test
    void rejectsPasswordExceedingMaximumLengthAfterNormalization() {
        String password = "\u0344".repeat(65);

        assertThatThrownBy(() -> PasswordPolicy.normalizeNewPassword(password))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PasswordPolicy.normalizeCredentials(password))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void preservesCaseAndWhitespace() {
        String password = "  MyTestPassword  ";

        assertThat(PasswordPolicy.normalizeNewPassword(password)).isEqualTo(password);
        assertThat(PasswordPolicy.normalizeCredentials(password)).isEqualTo(password);
        assertThat(PasswordPolicy.normalizeCredentials(" ")).isEqualTo(" ");
    }

    @Test
    void acceptsNonStringCharSequence() {
        String password = "MyTestPassword123";

        assertThat(PasswordPolicy.normalizeNewPassword(new StringBuilder(password)))
                .isEqualTo(password);
        assertThat(PasswordPolicy.normalizeCredentials(new StringBuilder(password)))
                .isEqualTo(password);
    }

    @Test
    void acceptsSurrogatePairsAmongBmpCharacters() {
        String password = "a".repeat(14) + "\uD83D\uDE00" + "b" + "\uD83D\uDE00";

        assertThat(PasswordPolicy.normalizeNewPassword(password)).isEqualTo(password);
        assertThat(PasswordPolicy.normalizeCredentials(password)).isEqualTo(password);
    }

    @ParameterizedTest(name = "[{index}]")
    @ValueSource(strings = {"\uD83D", "\uDE00", "\uD83D\uD83D", "\uD83DA", "\uD83DA\uDE00", "\uDE00\uD83D\uDE00"})
    void rejectsUnpairedSurrogates(String malformed) {
        String password = "a".repeat(15) + malformed;

        assertThatThrownBy(() -> PasswordPolicy.normalizeNewPassword(password))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Password must not contain unpaired surrogates");
        assertThatThrownBy(() -> PasswordPolicy.normalizeCredentials(password))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Password must not contain unpaired surrogates");
    }

    @Test
    void rejectsNullPasswords() {
        assertThatThrownBy(() -> PasswordPolicy.normalizeNewPassword(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PasswordPolicy.normalizeCredentials(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
