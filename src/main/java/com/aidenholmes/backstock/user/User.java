package com.aidenholmes.backstock.user;

import com.aidenholmes.backstock.common.persistence.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
@Table(name = "users")
class User extends AuditableEntity {

    private static final int PASSWORD_HASH_MAX_LENGTH = 255;
    private static final int ROLE_MAX_LENGTH = 20;

    @Column(nullable = false, length = EmailPolicy.MAX_LENGTH)
    private String email;

    @Column(nullable = false, length = PASSWORD_HASH_MAX_LENGTH)
    private String passwordHash;

    @Column(nullable = false)
    private long passwordVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = ROLE_MAX_LENGTH)
    private Role role;

    User(String email, Role role, String passwordHash) {
        this.email = EmailPolicy.normalize(email);
        this.role = role;
        this.passwordHash = passwordHash;
    }
}
