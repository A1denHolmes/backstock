package com.aidenholmes.backstock.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.NestedRuntimeException;
import org.springframework.core.convert.ConversionFailedException;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordHashingPropertiesTest {

    @ParameterizedTest
    @CsvSource({"4, 500ms, 500", "1, 1ms, 1"})
    void bindsValidPropertiesAndCreatesSinglePasswordEncoder(
            String permits, String acquireTimeout, int expectedMillis) {
        ApplicationContextRunner contextRunner = createContextRunner(permits, acquireTimeout);

        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();

            PasswordHashingProperties properties = context.getBean(PasswordHashingProperties.class);
            assertThat(properties)
                    .isEqualTo(new PasswordHashingProperties(
                            Integer.parseInt(permits), Duration.ofMillis(expectedMillis)));

            assertThat(context).hasSingleBean(PasswordEncoder.class);
            assertThat(context.getBean(PasswordEncoder.class))
                    .isExactlyInstanceOf(ConcurrencyLimitedPasswordEncoder.class);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1"})
    void rejectsInvalidPermits(String permits) {
        ApplicationContextRunner contextRunner = createContextRunner(permits, "500ms");

        contextRunner.run(context ->
                assertThat(context).hasFailed().getFailure().hasRootCauseInstanceOf(BindValidationException.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"999us", "0ms", "-1ms"})
    void rejectsInvalidAcquireTimeout(String acquireTimeout) {
        ApplicationContextRunner contextRunner = createContextRunner("4", acquireTimeout);

        contextRunner.run(context ->
                assertThat(context).hasFailed().getFailure().hasRootCauseInstanceOf(BindValidationException.class));
    }

    @Test
    void rejectsMissingPermits() {
        ApplicationContextRunner contextRunner = new ApplicationContextRunner()
                .withUserConfiguration(PasswordEncoderConfig.class)
                .withPropertyValues("backstock.security.password-hashing.acquire-timeout=500ms");

        contextRunner.run(context ->
                assertThat(context).hasFailed().getFailure().hasRootCauseInstanceOf(BindValidationException.class));
    }

    @Test
    void rejectsMissingAcquireTimeout() {
        ApplicationContextRunner contextRunner = new ApplicationContextRunner()
                .withUserConfiguration(PasswordEncoderConfig.class)
                .withPropertyValues("backstock.security.password-hashing.permits=4");

        contextRunner.run(context ->
                assertThat(context).hasFailed().getFailure().hasRootCauseInstanceOf(BindValidationException.class));
    }

    @ParameterizedTest
    @CsvSource({"abc, 500ms", "4, invalid"})
    void rejectsMalformedProperties(String permits, String acquireTimeout) {
        ApplicationContextRunner contextRunner = createContextRunner(permits, acquireTimeout);

        contextRunner.run(context -> assertThat(context)
                .hasFailed()
                .getFailure()
                .isInstanceOfSatisfying(
                        NestedRuntimeException.class,
                        exception -> assertThat(exception.contains(ConversionFailedException.class))
                                .isTrue()));
    }

    @Test
    void rejectsUnknownProperty() {
        ApplicationContextRunner contextRunner = new ApplicationContextRunner()
                .withUserConfiguration(PasswordEncoderConfig.class)
                .withPropertyValues(
                        "backstock.security.password-hashing.permits=4",
                        "backstock.security.password-hashing.acquire-timeout=500ms",
                        "backstock.security.password-hashing.unbound-property=42");

        contextRunner.run(context -> assertThat(context)
                .hasFailed()
                .getFailure()
                .hasRootCauseInstanceOf(UnboundConfigurationPropertiesException.class));
    }

    private static ApplicationContextRunner createContextRunner(String permits, String acquireTimeout) {
        return new ApplicationContextRunner()
                .withUserConfiguration(PasswordEncoderConfig.class)
                .withPropertyValues(
                        "backstock.security.password-hashing.permits=%s".formatted(permits),
                        "backstock.security.password-hashing.acquire-timeout=%s".formatted(acquireTimeout));
    }
}
