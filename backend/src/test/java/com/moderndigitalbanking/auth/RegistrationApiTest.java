package com.moderndigitalbanking.auth;

import com.moderndigitalbanking.ApiTestSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Verify the actual signup HTTP contract, atomic uniqueness and persisted credentials. */
class RegistrationApiTest extends ApiTestSupport {
    private static final String REGISTER = "/api/v1/auth/register";

    /** Encode a valid signup with explicit field values for each test. */
    private String body(String name, String email, String password) throws Exception {
        return mapper.writeValueAsString(Map.of("name", name, "email", email, "password", password));
    }

    @Test void shouldCreateSafeIdentityThenSignInUsingPersistedCredentials() throws Exception {
        var response = request("POST", REGISTER, body("  Nora Reed  ", " NORA@EXAMPLE.COM ", PASSWORD), "Bearer invalid");
        assertThat(response.statusCode()).isEqualTo(201);
        var result = json(response);
        assertThat(result.size()).isEqualTo(3);
        assertThat(result.path("name").asText()).isEqualTo("Nora Reed");
        assertThat(result.path("email").asText()).isEqualTo("nora@example.com");
        assertThat(result.path("id").asText()).matches("[a-f0-9-]{36}");
        assertThat(response.body()).doesNotContain("password", "token");
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        var row = jdbc.queryForMap("SELECT id,name,email,password_hash FROM users WHERE email=?", "nora@example.com");
        assertThat(row.get("id").toString()).isEqualTo(result.path("id").asText());
        assertThat(passwords.matches(PASSWORD, (String) row.get("password_hash"))).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
        var unsigned = request("GET", "/api/v1/auth/me", null);
        assertThat(unsigned.statusCode()).isEqualTo(401);
        var login = request("POST", "/api/v1/auth/login", mapper.writeValueAsString(Map.of("email", "nora@example.com", "password", PASSWORD)));
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(json(login).path("user")).isEqualTo(result);
        var me = request("GET", "/api/v1/auth/me", null, "Bearer " + json(login).path("token").asText());
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(json(me)).isEqualTo(result);
    }

    @Test void shouldRejectEveryMissingFieldAndInvalidBoundaryWithClearFeedback() throws Exception {
        for (String field : List.of("name", "email", "password")) {
            var values = new java.util.HashMap<>(Map.of("name", "Name", "email", "valid@example.com", "password", PASSWORD));
            values.remove(field);
            var response = request("POST", REGISTER, mapper.writeValueAsString(values));
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(json(response).path("errors").has(field)).isTrue();
        }
        for (var values : List.of(new RegisterRequest("", "bad", "short"),
                new RegisterRequest("N".repeat(31), "valid@example.com", PASSWORD),
                new RegisterRequest("Name", "a".repeat(255) + "@example.com", PASSWORD),
                new RegisterRequest("Name", "valid@example.com", "é".repeat(37)),
                new RegisterRequest("Name", "valid@example.com", "a".repeat(73)))) {
            var response = request("POST", REGISTER, mapper.writeValueAsString(values));
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(json(response).path("code").asText()).isEqualTo("VALIDATION_ERROR");
            assertThat(json(response).path("errors").size()).isPositive();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
    }

    @Test void shouldRejectMalformedJsonTypesUnknownFieldsAndTrailingDocuments() throws Exception {
        String valid = body("Name", "valid@example.com", PASSWORD);
        for (String input : List.of("{", "null", "[]", "{\"name\":123,\"email\":{},\"password\":true}",
                valid.substring(0, valid.length() - 1) + ",\"admin\":true}", valid + " {}")) {
            var response = request("POST", REGISTER, input);
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(json(response).path("code").asText()).isEqualTo("BAD_REQUEST");
            assertThat(response.body()).doesNotContain(PASSWORD, "SQLException");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
    }

    @Test void shouldRejectStoredMarkupAndSqlInjectionWithoutChangingIdentityTables() throws Exception {
        for (String name : List.of("<img src=x onerror=alert(1)>", "Robert'); DROP TABLE users;--", "../private")) {
            var response = request("POST", REGISTER, body(name, "attacker@example.com", PASSWORD));
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(json(response).path("errors").has("name")).isTrue();
        }
        var email = request("POST", REGISTER, body("Name", "' OR 1=1;--", PASSWORD));
        assertThat(email.statusCode()).isEqualTo(400);
        assertThat(json(email).path("errors").has("email")).isTrue();
        assertThat(repository.findByEmail("maya@example.com").orElseThrow().id()).isEqualTo(MAYA);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @Test void shouldReturn409ForDuplicateWithoutReplacingHashOrAddingUser() throws Exception {
        var before = repository.findByEmail("maya@example.com").orElseThrow();
        var response = request("POST", REGISTER, body("New name", " MAYA@EXAMPLE.COM ", "Different-password-2026"));
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(json(response).path("code").asText()).isEqualTo("DUPLICATE_EMAIL");
        assertThat(json(response).path("errors").path("email").asText()).isNotBlank();
        assertThat(repository.findByEmail("maya@example.com").orElseThrow()).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
    }

    @Test void shouldArbitrateConcurrentNormalizedDuplicateAtDatabaseBoundary() throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var futures = new ArrayList<java.util.concurrent.Future<java.net.http.HttpResponse<String>>>();
            for (String email : List.of("RACE@EXAMPLE.COM", " race@example.com ")) {
                String payload = body("Race Customer", email, PASSWORD);
                futures.add(executor.submit(() -> { start.await(); return request("POST", REGISTER, payload); }));
            }
            start.countDown();
            var first = futures.get(0).get(20, TimeUnit.SECONDS);
            var second = futures.get(1).get(20, TimeUnit.SECONDS);
            assertThat(List.of(first.statusCode(), second.statusCode())).containsExactlyInAnyOrder(201, 409);
            var created = first.statusCode() == 201 ? first : second;
            var rejected = first.statusCode() == 409 ? first : second;
            assertThat(json(rejected).path("code").asText()).isEqualTo("DUPLICATE_EMAIL");
            assertThat(repository.findByEmail("race@example.com").orElseThrow().id().toString())
                    .isEqualTo(json(created).path("id").asText());
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email='race@example.com'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sessions", Integer.class)).isZero();
    }

    @Test void shouldAllowOnlyExactPublicRegistrationMethodAndPath() throws Exception {
        for (String path : List.of(REGISTER, REGISTER + "/", REGISTER + "/extra", "/api/v1/auth/me")) {
            var response = request("GET", path, null);
            assertThat(response.statusCode()).isEqualTo(401);
            assertThat(json(response).path("code").asText()).isEqualTo("UNAUTHORIZED");
        }
        var extra = request("POST", REGISTER + "/extra", body("Name", "valid@example.com", PASSWORD));
        assertThat(extra.statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
    }
}
