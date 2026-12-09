package com.moderndigitalbanking.accounts;

import com.moderndigitalbanking.ApiTestSupport;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.*;

/** Verify real HTTP account contracts, ownership and database constraints with state re-queries. */
class AccountApiTest extends ApiTestSupport {
    @Test void createsListsReadsAndSummarizesPersistedOwnedAccounts() throws Exception {
        String bearer = "Bearer " + loginToken();
        var empty = request("GET", "/api/v1/dashboard", null, bearer);
        assertThat(empty.statusCode()).isEqualTo(200);
        assertThat(json(empty)).isEqualTo(mapper.readTree("{\"totalBalance\":\"0.00\",\"accountCount\":0,\"accounts\":[],\"recentActivity\":[]}"));
        var created = request("POST", "/api/v1/accounts", "{\"name\":\"Everyday\",\"type\":\"CHECKING\"}", bearer);
        assertThat(created.statusCode()).isEqualTo(201);
        var account = json(created);
        String id = account.get("id").asText();
        assertThat(id).matches("[0-9]{1,10}");
        assertThat(created.headers().firstValue("Location")).contains("/api/v1/accounts/" + id);
        assertThat(account.get("balance").isTextual()).isTrue();
        assertThat(account.get("balance").asText()).isEqualTo("0.00");
        assertThat(account.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(account.get("currency").asText()).isEqualTo("USD");
        assertThat(account.get("createdAt").asText()).isNotBlank();
        assertThat(account.size()).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT user_id FROM accounts WHERE id=?", UUID.class, id)).isEqualTo(MAYA);
        assertThat(jdbc.queryForObject("SELECT balance FROM accounts WHERE id=?", java.math.BigDecimal.class, id)).isEqualByComparingTo("0.00");
        var detail = request("GET", "/api/v1/accounts/" + id, null, bearer);
        assertThat(detail.statusCode()).isEqualTo(200);
        assertThat(json(detail)).isEqualTo(account);
        var list = request("GET", "/api/v1/accounts", null, bearer);
        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(json(list).get("items").get(0)).isEqualTo(account);
        jdbc.update("UPDATE accounts SET balance=98.76 WHERE id=?", id);
        var dashboard = request("GET", "/api/v1/dashboard", null, bearer);
        assertThat(dashboard.statusCode()).isEqualTo(200);
        assertThat(json(dashboard).get("totalBalance").asText()).isEqualTo("98.76");
        assertThat(json(dashboard).get("accountCount").asInt()).isEqualTo(1);
        assertThat(json(dashboard).get("accounts").get(0).get("balance").asText()).isEqualTo("98.76");
        assertThat(json(dashboard).get("recentActivity").isEmpty()).isTrue();
    }

    @Test void rejectsInvalidJsonFieldsAndUnsafeNamesWithoutRows() throws Exception {
        String bearer = "Bearer " + loginToken();
        for (String body : List.of("{}", "null", "{", "{\"name\":\"\",\"type\":\"CHECKING\"}",
                mapper.writeValueAsString(Map.of("name", "   ", "type", "SAVINGS")), "{\"name\":\"<script>\",\"type\":\"CHECKING\"}",
                mapper.writeValueAsString(Map.of("name", "x".repeat(31), "type", "SAVINGS")),
                mapper.writeValueAsString(Map.of("name", "bad\nname", "type", "SAVINGS")),
                "{\"name\":\"Valid\",\"type\":\"OTHER\"}", "{\"name\":null,\"type\":null}")) {
            var result = request("POST", "/api/v1/accounts", body, bearer);
            assertThat(result.statusCode()).as(body).isEqualTo(400);
            assertThat(json(result).has("message")).isTrue();
            assertThat(json(result).has("errors")).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class)).isZero();
    }

    @Test void rejectsIndependentlyMissingAndBlankFieldsWithoutChangingAccountCount() throws Exception {
        String bearer = "Bearer " + loginToken();
        int count = jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class);
        for (var invalid : Map.of(
                "{\"type\":\"CHECKING\"}", "name",
                "{\"name\":\"Valid\"}", "type",
                "{\"name\":\"Valid\",\"type\":\"\"}", "type",
                "{\"name\":\"Valid\",\"type\":\"   \"}", "type").entrySet()) {
            var result = request("POST", "/api/v1/accounts", invalid.getKey(), bearer);
            assertThat(result.statusCode()).as(invalid.getKey()).isEqualTo(400);
            var error = json(result);
            assertThat(error.get("code").asText()).isEqualTo("VALIDATION_ERROR");
            assertThat(error.get("message").asText()).isEqualTo("Check the highlighted fields.");
            assertThat(error.get("errors").isObject()).isTrue();
            assertThat(error.get("errors").size()).isEqualTo(1);
            assertThat(error.get("errors").path(invalid.getValue()).asText()).isNotBlank();
            assertThat(error.size()).isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class))
                    .as(invalid.getKey()).isEqualTo(count);
        }
    }

    @Test void rejectsObjectArrayAndBooleanFieldsWithoutChangingAccountCount() throws Exception {
        String bearer = "Bearer " + loginToken();
        int count = jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class);
        for (String value : List.of("{}", "[]", "true", "false")) {
            for (String body : List.of("{\"name\":" + value + ",\"type\":\"CHECKING\"}",
                    "{\"name\":\"Valid\",\"type\":" + value + "}")) {
                var result = request("POST", "/api/v1/accounts", body, bearer);
                assertThat(result.statusCode()).as(body).isEqualTo(400);
                assertThat(json(result)).as(body).isEqualTo(mapper.readTree(
                        "{\"code\":\"BAD_REQUEST\",\"message\":\"Send a valid JSON request.\",\"errors\":{}}"));
                assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class))
                        .as(body).isEqualTo(count);
            }
        }
    }

    @Test void hidesForeignAndMissingDetailsAndIsolatesListsAndTotals() throws Exception {
        String bearer = "Bearer " + loginToken();
        UUID other = UUID.randomUUID();
        repository.seedUser(other, "Other Customer", "other@example.com", passwords.encode(PASSWORD));
        var foreign = jdbc.queryForObject("INSERT INTO accounts(user_id,name,type,balance) VALUES (?, 'Foreign', 'SAVINGS',123.45) RETURNING id", String.class, other);
        var missing = request("GET", "/api/v1/accounts/missing", null, bearer);
        var denied = request("GET", "/api/v1/accounts/" + foreign, null, bearer);
        assertThat(missing.statusCode()).isEqualTo(404);
        assertThat(denied.statusCode()).isEqualTo(404);
        assertThat(json(denied)).isEqualTo(json(missing));
        assertThat(json(request("GET", "/api/v1/accounts", null, bearer)).get("items").isEmpty()).isTrue();
        assertThat(json(request("GET", "/api/v1/dashboard", null, bearer)).get("totalBalance").asText()).isEqualTo("0.00");
        assertThat(jdbc.queryForObject("SELECT balance FROM accounts WHERE id=?", java.math.BigDecimal.class, foreign)).isEqualByComparingTo("123.45");
    }

    @Test void protectsEveryRouteAgainstMissingMalformedExpiredAndRevokedSessions() throws Exception {
        String token = loginToken();
        for (String path : List.of("/api/v1/accounts", "/api/v1/accounts/1", "/api/v1/dashboard")) {
            assertThat(request("GET", path, null).statusCode()).isEqualTo(401);
            assertThat(request("GET", path, null, "Bearer invalid").statusCode()).isEqualTo(401);
        }
        assertThat(request("POST", "/api/v1/accounts", "{}" ).statusCode()).isEqualTo(401);
        jdbc.update("UPDATE sessions SET created_at=now()-interval '2 hours',expires_at=now()-interval '1 hour'");
        assertThat(request("GET", "/api/v1/dashboard", null, "Bearer " + token).statusCode()).isEqualTo(401);
        String fresh = loginToken();
        assertThat(request("POST", "/api/v1/auth/logout", null, "Bearer " + fresh).statusCode()).isEqualTo(204);
        assertThat(request("POST", "/api/v1/accounts", "{}", "Bearer " + fresh).statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Integer.class)).isZero();
    }

    @Test void databaseRejectsBrokenOwnershipEnumsNamesAndBalanceCapacity() {
        for (String assignment : List.of("name=''", "name='<unsafe>'", "type='OTHER'", "status='OTHER'", "currency='EUR'",
                "balance=-0.01", "balance=10000000000.00", "user_id='00000000-0000-0000-0000-000000000000'")) {
            String id = jdbc.queryForObject("INSERT INTO accounts(user_id,name,type) VALUES (?,'Valid','CHECKING') RETURNING id", String.class, MAYA);
            assertThatThrownBy(() -> jdbc.update("UPDATE accounts SET " + assignment + " WHERE id=?", id)).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT name FROM accounts WHERE id=?", String.class, id)).isEqualTo("Valid");
            assertThat(jdbc.queryForObject("SELECT balance FROM accounts WHERE id=?", java.math.BigDecimal.class, id)).isEqualByComparingTo("0.00");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE tablename='accounts' AND indexname='accounts_owner_created_idx'", Integer.class)).isEqualTo(1);
    }

    @Test void concurrentCreatesUseDistinctSequenceIdentifiers() throws Exception {
        String bearer = "Bearer " + loginToken();
        try (var pool = Executors.newFixedThreadPool(4)) {
            var tasks = java.util.stream.IntStream.range(0, 8).mapToObj(index ->
                    (java.util.concurrent.Callable<String>) () -> {
                        var result = request("POST", "/api/v1/accounts", "{\"name\":\"Concurrent\",\"type\":\"SAVINGS\"}", bearer);
                        assertThat(result.statusCode()).isEqualTo(201);
                        return json(result).get("id").asText();
                    }).toList();
            var ids = new java.util.ArrayList<String>();
            for (var future : pool.invokeAll(tasks)) ids.add(future.get());
            assertThat(ids).doesNotHaveDuplicates().allMatch(id -> id.matches("[0-9]{1,10}"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts WHERE user_id=?", Integer.class, MAYA)).isEqualTo(8);
        }
    }
}
