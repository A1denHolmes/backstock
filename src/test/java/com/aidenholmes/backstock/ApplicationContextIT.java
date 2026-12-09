package com.aidenholmes.backstock;

import static org.assertj.core.api.Assertions.assertThat;

import com.aidenholmes.backstock.common.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

class ApplicationContextIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void connectsToDatabase() {
        Integer actual = jdbcTemplate.queryForObject("SELECT 1", Integer.class);

        assertThat(actual).isEqualTo(1);
    }

    @Test
    void defaultUserIsNotCreated() {
        assertThat(applicationContext.getBeansOfType(InMemoryUserDetailsManager.class))
                .isEmpty();
    }
}
