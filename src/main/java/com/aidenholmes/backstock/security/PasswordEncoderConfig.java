package com.aidenholmes.backstock.security;

import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PasswordHashingProperties.class)
class PasswordEncoderConfig {

    private static final int SALT_LENGTH = 16;
    private static final int HASH_LENGTH = 32;
    private static final int PARALLELISM = 1;
    private static final int MEMORY_KIB = 19 * 1024;
    private static final int ITERATIONS = 2;
    private static final String ARGON2_ID = "argon2id";

    @Bean
    PasswordEncoder passwordEncoder(PasswordHashingProperties passwordHashingProperties) {
        Argon2PasswordEncoder argonEncoder =
                new Argon2PasswordEncoder(SALT_LENGTH, HASH_LENGTH, PARALLELISM, MEMORY_KIB, ITERATIONS);

        NormalizingPasswordEncoder normalizingEncoder = new NormalizingPasswordEncoder(
                new DelegatingPasswordEncoder(ARGON2_ID, Map.of(ARGON2_ID, argonEncoder)));

        return new ConcurrencyLimitedPasswordEncoder(normalizingEncoder, passwordHashingProperties);
    }
}
