package com.aidenholmes.backstock.security;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.Filter;
import java.security.Principal;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@BackstockWebMvcTest(controllers = SecurityConfigTest.ProbeController.class)
@Import(SecurityConfigTest.ProbeController.class)
class SecurityConfigTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private SecurityFilterChain securityFilterChain;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void securityHeadersAreWrittenWithoutCreatingSession() {
        MvcTestResult result = mvc.get().uri("/test/security/principal").exchange();

        assertThat(result).hasStatusOk().hasHeader("X-Content-Type-Options", "nosniff");
        assertThat(result.getRequest().getSession(false)).isNull();
    }

    @Test
    void sessionAuthenticationIsIgnored() {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        SecurityContext context = new SecurityContextImpl(authentication);
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);

        MvcTestResult result =
                mvc.get().uri("/test/security/principal").session(session).exchange();

        assertThat(result).hasStatusOk().hasBodyTextEqualTo("anonymous");
    }

    @Test
    void unusedSecurityFiltersAreAbsent() {
        List<Filter> filters = securityFilterChain.getFilters();

        assertThat(filters).hasAtLeastOneElementOfType(AuthorizationFilter.class);
        assertThat(filters).hasAtLeastOneElementOfType(HeaderWriterFilter.class);
        assertThat(filters)
                .doesNotHaveAnyElementsOfTypes(
                        CsrfFilter.class,
                        BasicAuthenticationFilter.class,
                        UsernamePasswordAuthenticationFilter.class,
                        LogoutFilter.class);
    }

    @Test
    void defaultUserIsNotCreated() {
        assertThat(applicationContext.getBeansOfType(InMemoryUserDetailsManager.class))
                .isEmpty();
    }

    @RestController
    @RequestMapping("/test/security")
    @TestComponent
    static class ProbeController {

        @GetMapping("/principal")
        String getPrincipal(@Nullable Principal principal) {
            return principal == null ? "anonymous" : principal.getName();
        }
    }
}
