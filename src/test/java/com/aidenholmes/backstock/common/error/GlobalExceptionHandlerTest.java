package com.aidenholmes.backstock.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.aidenholmes.backstock.common.web.PreconditionRequiredException;
import com.aidenholmes.backstock.security.BackstockWebMvcTest;
import com.aidenholmes.backstock.security.PasswordHashingOverloadedException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@BackstockWebMvcTest(GlobalExceptionHandlerTest.ThrowingController.class)
@Import(GlobalExceptionHandlerTest.ThrowingController.class)
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvcTester mvc;

    @Test
    void notFoundExceptionReturns404WithDetail() {
        assertThat(mvc.get().uri("/test/not-found"))
                .hasStatus(HttpStatus.NOT_FOUND)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail")
                .isEqualTo("Content not found");
    }

    @Test
    void conflictExceptionReturns409WithDetail() {
        assertThat(mvc.get().uri("/test/conflict"))
                .hasStatus(HttpStatus.CONFLICT)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail")
                .isEqualTo("Conflict occurred");
    }

    @Test
    void businessRuleExceptionReturns422WithDetail() {
        assertThat(mvc.get().uri("/test/unprocessable-content"))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail")
                .isEqualTo("Unprocessable content");
    }

    @Test
    void unexpectedExceptionReturns500WithoutInternalDetails() {
        MvcTestResult result = mvc.get().uri("/test/unexpected").exchange();

        assertThat(result)
                .hasStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result)
                .bodyJson()
                .doesNotHavePath("$.trace")
                .doesNotHavePath("$.exception")
                .extractingPath("$.detail")
                .isEqualTo("An unexpected error occurred");
        assertThat(result).bodyText().doesNotContain("secret");
    }

    @Test
    void unsupportedMethodReturns405AsProblemDetail() {
        assertThat(mvc.post().uri("/test/not-found"))
                .hasStatus(HttpStatus.METHOD_NOT_ALLOWED)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void invalidFieldReturns400WithFieldError() {
        MvcTestResult result = mvc.post()
                .uri("/test/validated")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name": ""}
                    """)
                .exchange();

        assertThat(result)
                .hasStatus(HttpStatus.BAD_REQUEST)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.errors[0].field")
                .isEqualTo("name");
        assertThat(result).bodyJson().extractingPath("$.errors[0].message").isNotEmpty();
    }

    @Test
    void malformedJsonReturns400WithoutFieldErrors() {
        MvcTestResult result = mvc.post()
                .uri("/test/validated")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":
                    """)
                .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST).hasContentType(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().doesNotHavePath("$.errors");
        assertThat(result).bodyText().doesNotContain("line:");
    }

    @Test
    void dataIntegrityViolationReturns409WithoutInternalDetails() {
        MvcTestResult result = mvc.post().uri("/test/duplicate").exchange();

        assertThat(result)
                .hasStatus(HttpStatus.CONFLICT)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail")
                .isEqualTo("The request conflicts with the current state of the data");
        assertThat(result).bodyText().doesNotContain("categories_slug_key");
    }

    @Test
    void optimisticLockingFailureReturns409WithoutInternalDetail() {
        MvcTestResult result = mvc.put().uri("/test/optimistic-locking-failure").exchange();

        assertThat(result)
                .hasStatus(HttpStatus.CONFLICT)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail")
                .isEqualTo("The resource was modified by another request. Reload it and try again");
        assertThat(result).bodyText().doesNotContain("leak-marker");
    }

    @Test
    void preconditionRequiredReturns428WithDetail() {
        assertThat(mvc.put().uri("/test/precondition-required"))
                .hasStatus(HttpStatus.PRECONDITION_REQUIRED)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail")
                .isEqualTo("Precondition required");
    }

    @Test
    void versionMismatchReturns412WithDetail() {
        assertThat(mvc.put().uri("/test/version-mismatch"))
                .hasStatus(HttpStatus.PRECONDITION_FAILED)
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .extractingPath("$.detail")
                .isEqualTo("Version mismatch");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void passwordHashingOverloadedReturns503WithRetryAfterWithoutLeakingSecrets(CapturedOutput output) {
        MvcTestResult result =
                mvc.post().uri("/test/password-hashing-overloaded").exchange();

        assertThat(result)
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .hasHeader(HttpHeaders.RETRY_AFTER, "1")
                .hasContentType(MediaType.APPLICATION_PROBLEM_JSON)
                .bodyJson()
                .doesNotHavePath("$.trace")
                .doesNotHavePath("$.exception")
                .extractingPath("$.status")
                .isEqualTo(503);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.detail")
                .isEqualTo("Password hashing is temporarily unavailable.");
        assertThat(result).bodyText().doesNotContain("secret-leak-marker");
        assertThat(output).doesNotContain("secret-leak-marker");
    }

    @RestController
    @TestComponent
    static class ThrowingController {

        @GetMapping("/test/not-found")
        void notFound() {
            throw new NotFoundException("Content not found");
        }

        @GetMapping("/test/conflict")
        void conflict() {
            throw new ConflictException("Conflict occurred");
        }

        @GetMapping("/test/unprocessable-content")
        void unprocessableContent() {
            throw new BusinessRuleException("Unprocessable content");
        }

        @GetMapping("/test/unexpected")
        void unexpected() {
            throw new IllegalStateException("secret internal detail");
        }

        @PostMapping("/test/validated")
        void validated(@Valid @RequestBody ValidatedRequest request) {}

        @PostMapping("/test/duplicate")
        void duplicate() {
            throw new DataIntegrityViolationException(
                    "Duplicate key value violates unique constraint \"categories_slug_key\"");
        }

        @PutMapping("/test/optimistic-locking-failure")
        void optimisticLockingFailure() {
            throw new OptimisticLockingFailureException("secret internal detail: \"leak-marker\"");
        }

        @PutMapping("/test/precondition-required")
        void preconditionRequired() {
            throw new PreconditionRequiredException("Precondition required");
        }

        @PutMapping("/test/version-mismatch")
        void versionMismatch() {
            throw new VersionMismatchException("Version mismatch");
        }

        @PostMapping("/test/password-hashing-overloaded")
        void passwordHashingOverloaded() {
            var exception = new PasswordHashingOverloadedException();
            exception.initCause(new IllegalStateException("secret-leak-marker"));
            throw exception;
        }
    }

    record ValidatedRequest(@NotBlank String name) {}
}
