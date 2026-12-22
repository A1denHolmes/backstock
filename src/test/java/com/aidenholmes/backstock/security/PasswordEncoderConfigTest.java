package com.aidenholmes.backstock.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordEncoderConfigTest {

    private final PasswordEncoder encoder =
            new PasswordEncoderConfig().passwordEncoder(new PasswordHashingProperties(4, Duration.ofMillis(500)));

    @Test
    void encodesPasswordWithConfiguredArgon2idParameters() {
        String encodedPassword = encoder.encode("random-password");

        String[] parts = encodedPassword.split("\\$");

        assertThat(encodedPassword).startsWith("{argon2id}$argon2id$v=19$m=19456,t=2,p=1$");
        assertThat(parts).hasSize(6);
        assertThat(Base64.getDecoder().decode(parts[4])).hasSize(16);
        assertThat(Base64.getDecoder().decode(parts[5])).hasSize(32);
    }

    @Test
    void matchesCorrectPassword() {
        String encodedPassword = encoder.encode("random-password");

        assertThat(encoder.matches("random-password", encodedPassword)).isTrue();
    }

    @Test
    void rejectsIncorrectPassword() {
        String encodedPassword = encoder.encode("random-password");

        assertThat(encoder.matches("incorrect-password", encodedPassword)).isFalse();
    }

    @Test
    void generatesDifferentSaltsForSamePassword() {
        String firstEncoded = encoder.encode("random-password");
        String secondEncoded = encoder.encode("random-password");

        String firstSalt = firstEncoded.split("\\$")[4];
        String secondSalt = secondEncoded.split("\\$")[4];

        assertThat(firstEncoded).isNotEqualTo(secondEncoded);
        assertThat(firstSalt).isNotEqualTo(secondSalt);
        assertThat(encoder.matches("random-password", firstEncoded)).isTrue();
        assertThat(encoder.matches("random-password", secondEncoded)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
            strings = {"{noop}$argon2id$v=19$m=19456,t=2,p=1$salt$hash", "argon2id$v=19$m=19456,t=2,p=1$salt$hash"})
    void rejectsUnsupportedAlgorithm(String encoded) {
        assertThatThrownBy(() -> encoder.matches("random-password", encoded))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void matchesCanonicallyEquivalentPasswords() {
        String encodedPassword = encoder.encode("e\u0301");

        assertThat(encoder.matches("\u00E9", encodedPassword)).isTrue();
    }

    @Test
    void matchesCanonicallyEquivalentPasswordsInReverseOrder() {
        String encodedPassword = encoder.encode("\u00E9");

        assertThat(encoder.matches("e\u0301", encodedPassword)).isTrue();
    }

    @Test
    void distinguishesPasswordsWithDifferentCase() {
        String encodedPassword = encoder.encode("MyTestPassword123");

        assertThat(encoder.matches("myTestPassword123", encodedPassword)).isFalse();
    }

    @Test
    void distinguishesPasswordsWithDifferentWhitespace() {
        String encodedPassword = encoder.encode(" MyTestPassword123 ");

        assertThat(encoder.matches("MyTestPassword123", encodedPassword)).isFalse();
        assertThat(encoder.matches(" MyTestPassword123", encodedPassword)).isFalse();
        assertThat(encoder.matches("MyTestPassword123 ", encodedPassword)).isFalse();
    }
}
