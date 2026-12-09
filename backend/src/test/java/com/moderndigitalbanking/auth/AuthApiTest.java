package com.moderndigitalbanking.auth;

import com.moderndigitalbanking.ApiTestSupport;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.*;

/** Exercise real HTTP authentication, validation and PostgreSQL integrity boundaries. */
class AuthApiTest extends ApiTestSupport {
    @Test void shouldLoginResolveIdentityAndRevokePersistedSession() throws Exception {
        var login = request("POST", "/api/v1/auth/login", mapper.writeValueAsString(
                Map.of("email", "MAYA@EXAMPLE.COM", "password", PASSWORD)));
        assertThat(login.statusCode()).isEqualTo(200);
        var body = json(login);
        assertThat(body.size()).isEqualTo(3);
        String token = body.get("token").asText();
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(Instant.parse(body.get("expiresAt").asText())).isAfter(Instant.now());
        assertThat(body.get("user").size()).isEqualTo(3);
        assertThat(body.at("/user/id").asText()).isEqualTo(MAYA.toString());
        assertThat(body.at("/user/email").asText()).isEqualTo("maya@example.com");
        assertThat(login.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        assertThat(login.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(login.body()).doesNotContain("password", "token_hash");
        assertThat(jdbc.queryForMap("SELECT * FROM sessions").get("token_hash")).isEqualTo(AuthService.hash(token));
        var me = request("GET", "/api/v1/auth/me", null, "Bearer " + token);
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(json(me)).isEqualTo(body.get("user"));
        var logout = request("POST", "/api/v1/auth/logout", null, "Bearer " + token);
        assertThat(logout.statusCode()).isEqualTo(204);
        assertThat(logout.body()).isEmpty();
        assertThat(jdbc.queryForMap("SELECT * FROM sessions").get("revoked_at")).isNotNull();
        assertUnauthorized(request("GET", "/api/v1/auth/me", null, "Bearer " + token));
        assertUnauthorized(request("POST", "/api/v1/auth/logout", null, "Bearer " + token));
    }

    @ParameterizedTest @ValueSource(strings = {"unknown@example.com", "maya@example.com"})
    void shouldRejectInvalidCredentialsWithoutWritingSession(String email) throws Exception {
        var response = request("POST", "/api/v1/auth/login", mapper.writeValueAsString(
                Map.of("email", email, "password", "wrong-password-2026")));
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(json(response).get("code").asText()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(json(response).get("message").asText()).isEqualTo("Email or password is incorrect.");
        assertThat(json(response).get("errors").size()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @ParameterizedTest @ValueSource(strings = {
        "{}", "{\"email\":\"maya@example.com\"}", "{\"password\":\"Riverbank-demo-2026\"}",
        "{\"email\":\"\",\"password\":\"Riverbank-demo-2026\"}",
        "{\"email\":\"not-email\",\"password\":\"Riverbank-demo-2026\"}",
        "{\"email\":\"maya@example.com\",\"password\":\"short\"}",
        "{\"email\":null,\"password\":null}",
        "{\"email\":\"' OR 1=1 --@example.com\",\"password\":\"Riverbank-demo-2026\"}"
    })
    void shouldReturnFieldErrorsForInvalidLogin(String body) throws Exception {
        var response = request("POST", "/api/v1/auth/login", body);
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response).get("code").asText()).isEqualTo("VALIDATION_ERROR");
        assertThat(json(response).get("errors").size()).isGreaterThan(0);
        assertThat(response.body()).doesNotContain(PASSWORD);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @ParameterizedTest @ValueSource(strings = {"{", "[]", "null", "{\"email\":{},\"password\":[]}",
        "{\"email\":\"maya@example.com\",\"password\":\"Riverbank-demo-2026\",\"admin\":true}", "{} {}"})
    void shouldRejectMalformedTypesUnknownFieldsAndTrailingJson(String body) throws Exception {
        var response = request("POST", "/api/v1/auth/login", body);
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response).get("code").asText()).isEqualTo("BAD_REQUEST");
        assertThat(json(response).get("errors").size()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @Test void shouldRejectOversizedCredentials() throws Exception {
        var response = request("POST", "/api/v1/auth/login", mapper.writeValueAsString(
                Map.of("email", "x".repeat(255) + "@example.com", "password", "x".repeat(73))));
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response).get("errors").has("email")).isTrue();
        assertThat(json(response).get("errors").has("password")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @Test void shouldRejectMissingInvalidDuplicateAndExpiredBearerOnBothProtectedEndpoints() throws Exception {
        for (String path : new String[]{"/api/v1/auth/me", "/api/v1/auth/logout"}) {
            String method = path.endsWith("me") ? "GET" : "POST";
            assertUnauthorized(request(method, path, null));
            for (String header : new String[]{"Basic abc", "Bearer short", "Bearer " + "a".repeat(43), "Bearer ../../secret"}) {
                assertUnauthorized(request(method, path, null, header));
            }
            String token = loginToken();
            assertUnauthorized(request(method, path, null, "Bearer " + token, "Bearer " + token));
            jdbc.update("UPDATE sessions SET created_at=?,expires_at=? WHERE token_hash=?",
                    Timestamp.from(Instant.now().minusSeconds(120)), Timestamp.from(Instant.now().minusSeconds(60)), AuthService.hash(token));
            assertUnauthorized(request(method, path, null, "Bearer " + token));
            assertThat(jdbc.queryForObject("SELECT revoked_at FROM sessions WHERE token_hash=?", Timestamp.class, AuthService.hash(token))).isNull();
        }
    }

    @Test void shouldServeHealthAndProtectUnknownRoutesWithoutLeakingResources() throws Exception {
        var health = request("GET", "/api/health", null);
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(json(health).get("status").asText()).isEqualTo("UP");
        assertUnauthorized(request("GET", "/api/v1/not-present", null));
        var missing = request("GET", "/api/v1/not-present", null, "Bearer " + loginToken());
        assertThat(missing.statusCode()).isEqualTo(404);
        assertThat(json(missing).get("code").asText()).isEqualTo("NOT_FOUND");
    }

    @Test void shouldEnforceUniqueIdentityHashForeignKeyExpiryAndCascadeConstraints() throws Exception {
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?", String.class, MAYA);
        assertThat(passwords.matches(PASSWORD, hash)).isTrue();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO users(id,name,email,password_hash) VALUES (?,?,?,?)",
                UUID.randomUUID(), "Duplicate", "maya@example.com", hash)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO users(id,name,email,password_hash) VALUES (?,?,?,?)",
                UUID.randomUUID(), null, "new@example.com", hash)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> repository.createSession("a".repeat(64), UUID.randomUUID(), Instant.now(), Instant.now().plusSeconds(60)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> repository.createSession("plaintext", MAYA, Instant.now(), Instant.now().plusSeconds(60)))
                .isInstanceOf(DataIntegrityViolationException.class);
        Instant now = Instant.now();
        assertThatThrownBy(() -> repository.createSession("b".repeat(64), MAYA, now, now)).isInstanceOf(DataIntegrityViolationException.class);
        String token = loginToken();
        jdbc.update("DELETE FROM users WHERE id=?", MAYA);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
        assertUnauthorized(request("GET", "/api/v1/auth/me", null, "Bearer " + token));
    }

    /** Verify the complete sanitized error contract for all protected rejections. */
    private void assertUnauthorized(java.net.http.HttpResponse<String> response) throws Exception {
        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(json(response).get("code").asText()).isEqualTo("UNAUTHORIZED");
        assertThat(json(response).get("message").asText()).isEqualTo("Sign in to continue.");
        assertThat(json(response).get("errors").size()).isZero();
    }
}
