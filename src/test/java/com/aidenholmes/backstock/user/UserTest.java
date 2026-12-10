package com.aidenholmes.backstock.user;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserTest {

    @Test
    void toStringDoesNotExposeSensitiveData() {
        User user = new User("user@example.com", Role.ADMIN, "SENSITIVE-DATA");

        String userString = user.toString();

        assertThat(userString).doesNotContain("user@example.com", "SENSITIVE-DATA");
    }
}
