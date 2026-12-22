package com.aidenholmes.backstock.security;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties(prefix = "backstock.security.password-hashing", ignoreUnknownFields = false)
@Validated
record PasswordHashingProperties(
        @Positive int permits,
        @NotNull @DurationMin(millis = 1) Duration acquireTimeout) {}
