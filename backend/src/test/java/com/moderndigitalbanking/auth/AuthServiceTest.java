package com.moderndigitalbanking.auth;

import com.moderndigitalbanking.ApiTestSupport;
import com.moderndigitalbanking.shared.ApiException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

/** Verify service branches with real PostgreSQL state and controlled expiry time. */
class AuthServiceTest extends ApiTestSupport {
    private static final Instant NOW = Instant.parse("2026-01-15T12:00:00Z");

    /** Construct the real service at an exact instant, without replacing its repository. */
    private AuthService serviceAt(Instant instant) {
        return new AuthService(repository, passwords, Clock.fixed(instant, ZoneOffset.UTC), Duration.ofHours(8));
    }

    @Test void shouldPersistOnlyDigestAndReturnSafeIdentityWhenCredentialsMatch() {
        var result = serviceAt(NOW).login(new LoginRequest(" MAYA@EXAMPLE.COM ", PASSWORD));
        assertThat(result.token()).matches("[A-Za-z0-9_-]{43}");
        assertThat(result.expiresAt()).isEqualTo(NOW.plus(Duration.ofHours(8)));
        assertThat(result.user().id()).isEqualTo(MAYA);
        assertThat(result.user().name()).isEqualTo("Maya Bennett");
        var row = jdbc.queryForMap("SELECT * FROM sessions");
        assertThat(row.get("token_hash")).isEqualTo(AuthService.hash(result.token())).isNotEqualTo(result.token());
        assertThat(row.get("user_id")).isEqualTo(MAYA);
        assertThat(result.toString()).doesNotContain(result.token());
        assertThat(serviceAt(NOW).me(result.token())).isEqualTo(result.user());
    }

    @ParameterizedTest @ValueSource(strings = {"wrong-password-2026", "ééééééééééééééééééééééééééééééééééééé"})
    void shouldRejectWrongOrExcessBytePasswordWithoutSession(String password) {
        assertThatThrownBy(() -> serviceAt(NOW).login(new LoginRequest("maya@example.com", password)))
                .isInstanceOf(ApiException.class).hasMessage("Email or password is incorrect.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @Test void shouldRejectUnknownIdentityWithoutSession() {
        assertThatThrownBy(() -> serviceAt(NOW).login(new LoginRequest("absent@example.com", PASSWORD)))
                .isInstanceOf(ApiException.class).hasMessage("Email or password is incorrect.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @Test void shouldIssueDistinctIndependentSessionsAndRevokeOnlyCurrentToken() {
        var first = serviceAt(NOW).login(new LoginRequest("maya@example.com", PASSWORD));
        var second = serviceAt(NOW).login(new LoginRequest("maya@example.com", PASSWORD));
        assertThat(first.token()).isNotEqualTo(second.token());
        serviceAt(NOW.plusSeconds(1)).logout(first.token());
        assertThat(jdbc.queryForObject("SELECT revoked_at FROM sessions WHERE token_hash=?", Timestamp.class,
                AuthService.hash(first.token())).toInstant()).isEqualTo(NOW.plusSeconds(1));
        assertThatThrownBy(() -> serviceAt(NOW.plusSeconds(1)).me(first.token())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> serviceAt(NOW.plusSeconds(1)).logout(first.token())).isInstanceOf(ApiException.class);
        assertThat(serviceAt(NOW.plusSeconds(1)).me(second.token()).id()).isEqualTo(MAYA);
    }

    @Test void shouldAcceptBeforeExpiryAndRejectAtExactExpiryWithoutRevoking() {
        var issued = serviceAt(NOW).login(new LoginRequest("maya@example.com", PASSWORD));
        assertThat(serviceAt(issued.expiresAt().minusNanos(1000)).me(issued.token()).id()).isEqualTo(MAYA);
        assertThatThrownBy(() -> serviceAt(issued.expiresAt()).me(issued.token())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> serviceAt(issued.expiresAt()).logout(issued.token())).isInstanceOf(ApiException.class);
        assertThat(jdbc.queryForMap("SELECT * FROM sessions").get("revoked_at")).isNull();
    }

    @ParameterizedTest @ValueSource(strings = {"", "short", "../../secret", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa="})
    void shouldRejectMalformedAndUnknownTokens(String token) {
        assertThatThrownBy(() -> serviceAt(NOW).me(token)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> serviceAt(NOW).logout(token)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> AuthService.hash(token)).isInstanceOf(ApiException.class);
    }

    @Test void shouldRejectNullAndWellShapedUnknownTokens() {
        assertThatThrownBy(() -> AuthService.hash(null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> serviceAt(NOW).me("a".repeat(43))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> serviceAt(NOW).logout("a".repeat(43))).isInstanceOf(ApiException.class);
    }

    @ParameterizedTest @ValueSource(strings = {"PT0S", "PT-1S", "PT24H1S"})
    void shouldRejectUnsafeSessionLifetime(String duration) {
        assertThatThrownBy(() -> new AuthService(repository, passwords, Clock.systemUTC(), Duration.parse(duration)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void shouldSeedIdempotentlyAndRejectInvalidSeedConfiguration() {
        var seed = new DemoUsers(repository, passwords, true, PASSWORD);
        seed.run();
        seed.run();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(2);
        assertThat(serviceAt(NOW).login(new LoginRequest("oliver@example.com", PASSWORD)).user().name())
                .isEqualTo("Oliver Chen");
        new DemoUsers(repository, passwords, false, "short").run();
        assertThatThrownBy(() -> new DemoUsers(repository, passwords, true, "short").run())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DemoUsers(repository, passwords, true, "é".repeat(37)).run())
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(2);
    }

    @Test void shouldKeepExistingIdentityAndPasswordWhenSeedRunsAgain() {
        repository.seedUser(UUID.randomUUID(), "Replacement", "maya@example.com", passwords.encode("Different-password-2026"));
        assertThat(repository.findByEmail("maya@example.com").orElseThrow().name()).isEqualTo("Maya Bennett");
        assertThat(serviceAt(NOW).login(new LoginRequest("maya@example.com", PASSWORD)).user().id()).isEqualTo(MAYA);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
    }
}
