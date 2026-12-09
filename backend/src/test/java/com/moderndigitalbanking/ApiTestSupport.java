package com.moderndigitalbanking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moderndigitalbanking.auth.AuthRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/** Run real HTTP fixtures against an explicitly isolated PostgreSQL database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class ApiTestSupport {
    protected static final UUID MAYA = UUID.fromString("81c4d640-cd04-42c3-a08a-c26c1e76a942");
    protected static final String PASSWORD = "Riverbank-demo-2026";

    /** Reject unsafe test targets before datasource provisioning or migrations can run. */
    @org.springframework.test.context.DynamicPropertySource
    static void isolateDatabase(org.springframework.test.context.DynamicPropertyRegistry registry) {
        String name = System.getenv().getOrDefault("TEST_DB_NAME", "banking_sessions_test");
        if (!name.matches("[a-z][a-z0-9_]*_test")) {
            throw new IllegalStateException("Tests require an isolated database ending in _test");
        }
        registry.add("app.database-name", () -> name);
    }
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected AuthRepository repository;
    @Autowired protected PasswordEncoder passwords;
    @Autowired protected ObjectMapper mapper;
    @LocalServerPort private int port;
    @Value("${app.database-name}") private String databaseName;
    private final HttpClient client = HttpClient.newHttpClient();

    /** Refuse destructive fixtures outside a test database and reset only identities. */
    @BeforeEach
    protected void resetIdentity() {
        if (!databaseName.matches("[a-z][a-z0-9_]*_test")) {
            throw new IllegalStateException("Tests require an isolated database ending in _test");
        }
        jdbc.update("DELETE FROM sessions");
        jdbc.update("DELETE FROM users");
        repository.seedUser(MAYA, "Maya Bennett", "maya@example.com", passwords.encode(PASSWORD));
    }

    /** Send a real request without automatic redirects or cookie authentication. */
    protected HttpResponse<String> request(String method, String path, String body, String... authorization) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        for (String header : authorization) builder.header("Authorization", header);
        if (body != null) builder.header("Content-Type", "application/json");
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** Decode only response JSON, keeping assertions in each behavior test. */
    protected JsonNode json(HttpResponse<String> response) throws Exception {
        return mapper.readTree(response.body());
    }

    /** Obtain a real issued session for protected endpoint tests. */
    protected String loginToken() throws Exception {
        var response = request("POST", "/api/v1/auth/login", mapper.writeValueAsString(
                java.util.Map.of("email", "maya@example.com", "password", PASSWORD)));
        org.assertj.core.api.Assertions.assertThat(response.statusCode()).isEqualTo(200);
        return json(response).get("token").asText();
    }
}
