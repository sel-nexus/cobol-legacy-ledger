package com.moderndigitalbanking.auth;

import com.moderndigitalbanking.ApiTestSupport;
import com.moderndigitalbanking.auth.RegistrationService.RegistrationException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import static org.assertj.core.api.Assertions.*;

/** Exercise signup service branches against real PostgreSQL, never mocked persistence. */
class RegistrationServiceTest extends ApiTestSupport {
    @Autowired private RegistrationService service;

    @Test void shouldNormalizePersistAndHashWithoutSession() {
        var result = service.register(new RegisterRequest("  Élodie O'Neil  ", " ELODIE@EXAMPLE.COM ", PASSWORD));
        var stored = repository.findByEmail("elodie@example.com").orElseThrow();
        assertThat(result.id()).isEqualTo(stored.id());
        assertThat(result.name()).isEqualTo("Élodie O'Neil");
        assertThat(result.email()).isEqualTo("elodie@example.com");
        assertThat(stored.passwordHash()).matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}").isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, stored.passwordHash())).isTrue();
        assertThat(passwords.matches("wrong-password", stored.passwordHash())).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @Test void shouldAcceptNameAndPasswordBoundariesWithDistinctSaltedHashes() {
        for (String password : List.of("a".repeat(12), "a".repeat(72), "é".repeat(36))) {
            String email = "boundary" + password.length() + "@example.com";
            var result = service.register(new RegisterRequest("N".repeat(30), email, password));
            assertThat(passwords.matches(password, repository.findByEmail(result.email()).orElseThrow().passwordHash())).isTrue();
        }
        service.register(new RegisterRequest("A", "same-password@example.com", "a".repeat(12)));
        assertThat(repository.findByEmail("same-password@example.com").orElseThrow().passwordHash())
                .isNotEqualTo(repository.findByEmail("boundary12@example.com").orElseThrow().passwordHash());
    }

    @Test void shouldRejectMissingInvalidOversizedAndMarkupFieldsWithoutWriting() {
        var invalid = List.of(new RegisterRequest(null, null, null), new RegisterRequest(" ", "bad", "short"),
                new RegisterRequest("N".repeat(31), "ok@example.com", PASSWORD),
                new RegisterRequest("<script>alert(1)</script>", "ok@example.com", PASSWORD),
                new RegisterRequest("Name", "a".repeat(255) + "@example.com", PASSWORD),
                new RegisterRequest("Name", "ok@example.com", "a".repeat(73)),
                new RegisterRequest("Name", "ok@example.com", "é".repeat(37)),
                new RegisterRequest("Name", "ok@example.com", " ".repeat(12)));
        for (var input : invalid) {
            assertThatThrownBy(() -> service.register(input)).isInstanceOfSatisfying(RegistrationException.class, error -> {
                assertThat(error.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                assertThat(error.errors()).isNotEmpty();
            });
        }
        assertThatThrownBy(() -> service.register(null)).isInstanceOf(RegistrationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @Test void shouldRejectNormalizedDuplicateWithoutReplacingOriginalCredentials() {
        var original = repository.findByEmail("maya@example.com").orElseThrow();
        assertThatThrownBy(() -> service.register(new RegisterRequest("Replacement", " MAYA@EXAMPLE.COM ", "Different-password-2026")))
                .isInstanceOfSatisfying(RegistrationException.class, error -> {
                    assertThat(error.status()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.code()).isEqualTo("DUPLICATE_EMAIL");
                    assertThat(error.errors()).containsKey("email");
                });
        assertThat(repository.findByEmail("maya@example.com").orElseThrow()).isEqualTo(original);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
    }

    @Test void shouldRedactRequestCredentialsInDiagnosticText() {
        assertThat(new RegisterRequest("Name", "private@example.com", PASSWORD).toString())
                .doesNotContain(PASSWORD, "private@example.com");
    }
}
