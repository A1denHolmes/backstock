package com.aidenholmes.backstock.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class NormalizingPasswordEncoderTest {

    @Mock
    private PasswordEncoder mockEncoder;

    private NormalizingPasswordEncoder encoder;

    @BeforeEach
    void setUp() {
        encoder = new NormalizingPasswordEncoder(mockEncoder);
    }

    @Test
    void delegatesEncodingWithNormalizedPassword() {
        when(mockEncoder.encode("é")).thenReturn("encoded");

        String encoded = encoder.encode("e\u0301");

        verify(mockEncoder).encode("é");
        assertThat(encoded).isEqualTo("encoded");
    }

    @Test
    void delegatesMatchingWithNormalizedPassword() {
        when(mockEncoder.matches("é", "e\u0301")).thenReturn(true);
        when(mockEncoder.matches("é", "e")).thenReturn(false);

        boolean matches = encoder.matches("e\u0301", "e\u0301");
        boolean notMatches = encoder.matches("e\u0301", "e");

        verify(mockEncoder).matches("é", "e\u0301");
        verify(mockEncoder).matches("é", "e");
        assertThat(matches).isTrue();
        assertThat(notMatches).isFalse();
    }

    @Test
    void delegatesUpgradeEncoding() {
        when(mockEncoder.upgradeEncoding("upgrade")).thenReturn(true);
        when(mockEncoder.upgradeEncoding("dont-upgrade")).thenReturn(false);

        boolean upgrade = encoder.upgradeEncoding("upgrade");
        boolean dontUpgrade = encoder.upgradeEncoding("dont-upgrade");

        verify(mockEncoder).upgradeEncoding("upgrade");
        verify(mockEncoder).upgradeEncoding("dont-upgrade");
        assertThat(upgrade).isTrue();
        assertThat(dontUpgrade).isFalse();
    }

    @ParameterizedTest
    @CsvSource(
            value = {"NULL, hash", "'', hash", "password, NULL", "password, ''"},
            nullValues = "NULL")
    void rejectsMissingCredentialsWithoutDelegating(String rawPassword, String encodedPassword) {
        assertThat(encoder.matches(rawPassword, encodedPassword)).isFalse();

        verifyNoInteractions(mockEncoder);
    }

    @Test
    void returnsNullWhenEncodingNullPassword() {
        assertThat(encoder.encode(null)).isNull();

        verifyNoInteractions(mockEncoder);
    }

    @Test
    void delegatesUpgradeEncodingForNullHash() {
        when(mockEncoder.upgradeEncoding(null)).thenReturn(false);

        assertThat(encoder.upgradeEncoding(null)).isFalse();

        verify(mockEncoder).upgradeEncoding(null);
    }

    @Test
    void rejectsEmptyPasswordBeforeEncoding() {
        assertThatThrownBy(() -> encoder.encode("")).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(mockEncoder);
    }

    @ParameterizedTest(name = "[{index}]")
    @MethodSource("invalidCredentials")
    void rejectsInvalidPasswordBeforeEncoding(String password) {
        assertThatThrownBy(() -> encoder.encode(password)).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(mockEncoder);
    }

    @ParameterizedTest(name = "[{index}]")
    @MethodSource("invalidCredentials")
    void rejectsInvalidCredentialsBeforeMatching(String password) {
        assertThatThrownBy(() -> encoder.matches(password, "encoded")).isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(mockEncoder);
    }

    static Stream<String> invalidCredentials() {
        return Stream.of("\uD83D", "a".repeat(129));
    }

    @Test
    void propagatesDelegateFailure() {
        IllegalStateException failure = new IllegalStateException("Encoding unavailable");
        when(mockEncoder.matches("\u00E9", "encoded")).thenThrow(failure);

        assertThatThrownBy(() -> encoder.matches("e\u0301", "encoded")).isSameAs(failure);
    }
}
