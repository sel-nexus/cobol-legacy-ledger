package com.moderndigitalbanking;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

/** Verify identity, account, movement, history and dashboard through real HTTP and PostgreSQL. */
class BankingIntegrationTest extends ApiTestSupport {
    @Test void registrationToLedgerPreservesMoneyAndRevokesAccess() throws Exception {
        var registered = request("POST", "/api/v1/auth/register", mapper.writeValueAsString(Map.of(
                "name", "Casey Morgan", "email", "casey@example.com", "password", PASSWORD)));
        assertThat(registered.statusCode()).isEqualTo(201);
        var signedIn = request("POST", "/api/v1/auth/login", mapper.writeValueAsString(Map.of(
                "email", "casey@example.com", "password", PASSWORD)));
        assertThat(signedIn.statusCode()).isEqualTo(200);
        String bearer = "Bearer " + json(signedIn).get("token").asText();
        var first = request("POST", "/api/v1/accounts", "{\"name\":\"Everyday\",\"type\":\"CHECKING\"}", bearer);
        var second = request("POST", "/api/v1/accounts", "{\"name\":\"Reserve\",\"type\":\"SAVINGS\"}", bearer);
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(201);
        String source = json(first).get("id").asText(), target = json(second).get("id").asText();
        var deposit = request("POST", "/api/v1/accounts/" + source + "/deposit",
                "{\"amount\":\"150.35\",\"description\":\"Integration salary\"}", bearer);
        assertThat(deposit.statusCode()).isEqualTo(201);
        var transfer = request("POST", "/api/v1/transfers", mapper.writeValueAsString(Map.of(
                "sourceAccountId", source, "targetAccountId", target, "amount", "50.10", "description", "Reserve funding")), bearer);
        assertThat(transfer.statusCode()).isEqualTo(201);
        assertThat(json(transfer).get("sourceBalance").asText()).isEqualTo("100.25");
        assertThat(json(transfer).get("targetBalance").asText()).isEqualTo("50.10");
        var rejected = request("POST", "/api/v1/accounts/" + source + "/withdraw",
                "{\"amount\":\"101.00\",\"description\":\"Rejected debit\"}", bearer);
        assertThat(rejected.statusCode()).isEqualTo(409);
        var history = request("GET", "/api/v1/history", null, bearer);
        assertThat(history.statusCode()).isEqualTo(200);
        assertThat(json(history).get("total").asInt()).isEqualTo(3);
        var dashboard = request("GET", "/api/v1/dashboard", null, bearer);
        assertThat(dashboard.statusCode()).isEqualTo(200);
        assertThat(json(dashboard).get("totalBalance").asText()).isEqualTo("150.35");
        assertThat(json(dashboard).get("recentActivity").size()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT sum(balance) FROM accounts WHERE id IN (?,?)",
                java.math.BigDecimal.class, source, target)).isEqualByComparingTo("150.35");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history WHERE reference=?", Integer.class,
                java.util.UUID.fromString(json(transfer).get("reference").asText()))).isEqualTo(2);
        assertThat(request("POST", "/api/v1/auth/logout", null, bearer).statusCode()).isEqualTo(204);
        for (String path : new String[]{"/api/v1/accounts", "/api/v1/dashboard", "/api/v1/history"}) {
            assertThat(request("GET", path, null, bearer).statusCode()).isEqualTo(401);
        }
    }

    @Test void foreignAccountFailureDoesNotLeakOrMutateDownstreamState() throws Exception {
        String ownerToken = "Bearer " + loginToken();
        var created = request("POST", "/api/v1/accounts", "{\"name\":\"Private\",\"type\":\"CHECKING\"}", ownerToken);
        assertThat(created.statusCode()).isEqualTo(201);
        String id = json(created).get("id").asText();
        var signup = request("POST", "/api/v1/auth/register", mapper.writeValueAsString(Map.of(
                "name", "Other Customer", "email", "other@example.com", "password", PASSWORD)));
        assertThat(signup.statusCode()).isEqualTo(201);
        var login = request("POST", "/api/v1/auth/login", mapper.writeValueAsString(Map.of(
                "email", "other@example.com", "password", PASSWORD)));
        assertThat(login.statusCode()).isEqualTo(200);
        String foreign = "Bearer " + json(login).get("token").asText();
        assertThat(request("GET", "/api/v1/accounts/" + id, null, foreign).statusCode()).isEqualTo(404);
        assertThat(request("POST", "/api/v1/accounts/" + id + "/deposit", "{\"amount\":\"1.00\"}", foreign).statusCode()).isEqualTo(404);
        assertThat(request("GET", "/api/v1/history?accountId=" + id, null, foreign).statusCode()).isEqualTo(404);
        assertThat(json(request("GET", "/api/v1/dashboard", null, foreign)).get("accountCount").asInt()).isZero();
        assertThat(jdbc.queryForObject("SELECT balance FROM accounts WHERE id=?", java.math.BigDecimal.class, id)).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history", Integer.class)).isZero();
    }
}
