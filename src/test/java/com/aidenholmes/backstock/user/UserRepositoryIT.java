package com.aidenholmes.backstock.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import com.aidenholmes.backstock.common.PostgresContainerSupport;
import com.aidenholmes.backstock.config.JpaAuditingConfig;
import java.util.Objects;
import java.util.Optional;
import org.hibernate.exception.DataException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@Import(JpaAuditingConfig.class)
class UserRepositoryIT extends PostgresContainerSupport {

    private static final String INSERT_USER = """
        INSERT INTO users (
            email,
            password_hash,
            password_version,
            role,
            created_at,
            updated_at
        )
        VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
    """;

    @Autowired
    private UserRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @ParameterizedTest(name = "{0}")
    @EnumSource(Role.class)
    void userIsStoredAndFoundByCanonicalEmail(Role role) {
        persistUser("  User@Example.COM  ", role);

        Optional<User> found = repository.findByEmail("user@example.com");

        assertThat(found).isPresent();
        User user = found.get();

        assertThat(user.getId()).isNotNull();
        assertThat(user.getEmail()).isEqualTo("user@example.com");
        assertThat(user.getPasswordHash()).isEqualTo("password-hash");
        assertThat(user.getPasswordVersion()).isEqualTo(0);
        assertThat(user.getRole()).isEqualTo(role);
        assertThat(user.getCreatedAt()).isNotNull();
        assertThat(user.getUpdatedAt()).isNotNull();
    }

    @Test
    void unknownEmailIsNotFound() {
        persistUser("example@email.com", Role.ADMIN);

        Optional<User> empty = repository.findByEmail("another@email.com");

        assertThat(empty).isEmpty();
    }

    @Test
    void existingEmailIsDetected() {
        persistUser("example@email.com", Role.ADMIN);

        boolean exists = repository.existsByEmail("example@email.com");

        assertThat(exists).isTrue();
    }

    @Test
    void unknownEmailIsFree() {
        persistUser("example@email.com", Role.ADMIN);

        boolean exists = repository.existsByEmail("another@email.com");

        assertThat(exists).isFalse();
    }

    @Test
    void adminRoleIsDetected() {
        persistUser("example@email.com", Role.ADMIN);

        boolean exists = repository.existsByRole(Role.ADMIN);

        assertThat(exists).isTrue();
    }

    @Test
    void adminRoleIsNotDetectedWhenOnlyBuyerExists() {
        persistUser("example@email.com", Role.BUYER);

        boolean exists = repository.existsByRole(Role.ADMIN);

        assertThat(exists).isFalse();
    }

    @Test
    void duplicateCanonicalEmailCannotBeStored() {
        persistUser("example@email.com", Role.ADMIN);

        assertThatThrownBy(
                        () -> repository.saveAndFlush(new User("  EXAMPLE@Email.COM  ", Role.ADMIN, "password-hash")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(
                        PSQLException.class,
                        cause -> assertThat(cause.getSQLState()).isEqualTo("23505"));
    }

    @Test
    void invalidRoleCannotBeStored() {
        assertThatThrownBy(() -> jdbcTemplate.update(INSERT_USER, "example@email.com", "password-hash", 0, "SELLER"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(
                        PSQLException.class,
                        cause -> assertThat(cause.getSQLState()).isEqualTo("23514"));
    }

    @Test
    void passwordVersionDefaultsToZero() {
        String insertUser = """
            INSERT INTO users (
                email,
                password_hash,
                role,
                created_at,
                updated_at
            )
            VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
        """;
        jdbcTemplate.update(insertUser, "example@email.com", "password-hash", "ADMIN");

        User user = repository.findByEmail("example@email.com").orElseThrow();

        assertThat(user.getPasswordVersion()).isEqualTo(0L);
    }

    @Test
    void negativePasswordVersionCannotBeStored() {
        assertThatThrownBy(() -> jdbcTemplate.update(INSERT_USER, "example@email.com", "password-hash", -1, "ADMIN"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .rootCause()
                .isInstanceOfSatisfying(
                        PSQLException.class,
                        cause -> assertThat(cause.getSQLState()).isEqualTo("23514"));
    }

    @Test
    void positivePasswordVersionCanBeStored() {
        jdbcTemplate.update(INSERT_USER, "example@email.com", "password-hash", 3_000_000_000L, "ADMIN");

        User user = repository.findByEmail("example@email.com").orElseThrow();

        assertThat(user.getPasswordVersion()).isEqualTo(3_000_000_000L);
    }

    @Test
    void emailAtMaximumLengthCanBeStored() {
        String email = "   " + "a".repeat(63) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(62);

        long id = assertDoesNotThrow(() -> persistUser(email, Role.ADMIN));
        User user = repository.findById(id).orElseThrow();

        assertThat(user.getEmail()).hasSize(254);
    }

    @Test
    void emailExceedingMaximumLengthAfterNormalizationCannotBeStored() {
        String email = "\u0130" + "a".repeat(62) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(62);

        assertThatThrownBy(() -> persistUser(email, Role.ADMIN))
                .isInstanceOfSatisfying(
                        DataException.class,
                        exception -> assertThat(exception.getSQLState()).isEqualTo("22001"));
    }

    private long persistUser(String email, Role role) {
        long id = Objects.requireNonNull(entityManager
                .persistAndFlush(new User(email, role, "password-hash"))
                .getId());
        entityManager.clear();
        return id;
    }
}
