package com.moderndigitalbanking.history;

import com.moderndigitalbanking.ApiTestSupport;
import com.moderndigitalbanking.accounts.*;
import com.moderndigitalbanking.movement.*;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.*;

/** Verify real HTTP history filters, isolation, ordering and persisted constraints. */
class HistoryApiTest extends ApiTestSupport {
    @Autowired AccountService accounts;
    @Autowired MovementService movements;
    @Test void filtersEveryParameterWithInclusiveUtcDatesAndStablePagination() throws Exception {
        String token = loginToken();
        var a = accounts.create(MAYA, new CreateAccountRequest("Everyday", "CHECKING"));
        var b = accounts.create(MAYA, new CreateAccountRequest("Reserve", "SAVINGS"));
        var deposit = movements.deposit(MAYA, a.id(), new AmountRequest("100.25", "Salary 100%_!"));
        movements.withdraw(MAYA, a.id(), new AmountRequest("1.10", "Lunch"));
        var transfer = movements.transfer(MAYA, new TransferRequest(a.id(), b.id(), "10.15", "Reserve"));
        jdbc.update("UPDATE history SET created_at='2026-04-01T00:00:00Z' WHERE id=?", deposit.id());
        jdbc.update("UPDATE history SET created_at='2026-04-02T23:59:59.999999Z' WHERE type='WITHDRAWAL'");
        jdbc.update("UPDATE history SET created_at='2026-04-03T00:00:00Z' WHERE reference=?", transfer.reference());
        var expected = jdbc.queryForList("SELECT id::text FROM history WHERE user_id=? ORDER BY created_at DESC,id DESC", String.class, MAYA);
        JsonNode all = get("", token);
        assertThat(all.get("total").asLong()).isEqualTo(4); assertThat(all.get("page").asInt()).isZero(); assertThat(all.get("size").asInt()).isEqualTo(20);
        assertThat(ids(all)).containsExactlyElementsOf(expected);
        assertThat(get("accountId="+a.id(), token).get("total").asInt()).isEqualTo(3);
        for (String type : List.of("DEPOSIT", "WITHDRAWAL", "TRANSFER_IN", "TRANSFER_OUT")) {
            var filtered = get("type="+type, token); assertThat(filtered.get("total").asInt()).isEqualTo(1);
            assertThat(filtered.get("items").get(0).get("type").asText()).isEqualTo(type);
        }
        assertThat(get("q=salary", token).get("total").asInt()).isEqualTo(1);
        assertThat(get("q="+transfer.reference(), token).get("total").asInt()).isEqualTo(2);
        assertThat(get("from=2026-04-02", token).get("total").asInt()).isEqualTo(3);
        assertThat(get("to=2026-04-02", token).get("total").asInt()).isEqualTo(2);
        assertThat(get("from=2026-04-02&to=2026-04-02", token).get("total").asInt()).isEqualTo(1);
        assertThat(get("accountId="+a.id()+"&q=salary&type=DEPOSIT&from=2026-04-01&to=2026-04-01&page=0&size=1", token).get("items").get(0).get("amount").asText()).isEqualTo("100.25");
        var first = get("page=0&size=2", token); var second = get("page=1&size=2", token);
        assertThat(ids(first)).containsExactlyElementsOf(expected.subList(0,2)); assertThat(ids(second)).containsExactlyElementsOf(expected.subList(2,4));
        assertThat(second.get("total").asInt()).isEqualTo(4); assertThat(second.get("page").asInt()).isEqualTo(1);
        assertThat(get("page=2&size=2", token).get("items")).isEmpty();
        assertThat(get("q=no-match", token).get("total").asInt()).isZero();
        var dashboardResponse = request("GET", "/api/v1/dashboard", null, "Bearer "+token);
        assertThat(dashboardResponse.statusCode()).isEqualTo(200);
        assertThat(json(dashboardResponse).get("totalBalance").asText()).isEqualTo(jdbc.queryForObject("SELECT sum(balance)::text FROM accounts WHERE user_id=?", String.class, MAYA));
        assertThat(json(dashboardResponse).get("recentActivity").size()).isEqualTo(4);
    }
    @Test void treatsSearchAsLiteralAndNeverLeaksOtherOwnersOrInternals() throws Exception {
        String token = loginToken();
        var owned = accounts.create(MAYA, new CreateAccountRequest("Owned", "CHECKING"));
        movements.deposit(MAYA, owned.id(), new AmountRequest("1.00", "100%_!"));
        UUID outsider = UUID.randomUUID(); repository.seedUser(outsider, "Other", "other@example.com", passwords.encode(PASSWORD));
        var foreign = accounts.create(outsider, new CreateAccountRequest("Private", "CHECKING"));
        movements.deposit(outsider, foreign.id(), new AmountRequest("9.99", "Secret"));
        assertThat(get("", token).get("total").asInt()).isEqualTo(1);
        for (String text : List.of("%", "_", "!", "100%_!")) assertThat(get("q="+encode(text), token).get("total").asInt()).isEqualTo(1);
        for (String text : List.of("' OR 1=1--", "<script>alert(1)</script>", "Secret", "100%X")) assertThat(get("q="+encode(text), token).get("total").asInt()).isZero();
        String missingBody = null;
        for (String id : List.of("missing", foreign.id(), "' OR 1=1--")) {
            var rejected = request("GET", "/api/v1/history?accountId="+encode(id), null, "Bearer "+token);
            assertThat(rejected.statusCode()).isEqualTo(404); if (missingBody == null) missingBody = rejected.body(); else assertThat(rejected.body()).isEqualTo(missingBody);
            assertThat(rejected.body()).doesNotContain(foreign.id(), "Secret", "SQLException", "user_id");
        }
        assertThat(request("GET", "/api/v1/history", null).statusCode()).isEqualTo(401);
        assertThat(request("GET", "/api/v1/history", null, "Bearer invalid").statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history", Integer.class)).isEqualTo(2);
    }
    @Test void returnsSanitized400ForEveryInvalidFilterAndEnforcesLedgerConstraints() throws Exception {
        String token = loginToken();
        for (String query : List.of("page=-1", "page=x", "page=2147483648", "page=", "size=0", "size=101", "size=x", "size=", "type=INVALID", "type=deposit", "from=bad", "to=2026-02-30", "from=2026-04-02&to=2026-04-01", "q="+"x".repeat(101))) {
            var rejected = request("GET", "/api/v1/history?"+query, null, "Bearer "+token);
            assertThat(rejected.statusCode()).as(query).isEqualTo(400); assertThat(json(rejected).get("code").asText()).isEqualTo("VALIDATION_ERROR");
            assertThat(rejected.body()).doesNotContain("SQLException", "SELECT", "stackTrace");
        }
        assertThat(get("size=100&q="+"x".repeat(100), token).get("items")).isEmpty();
        var a = accounts.create(MAYA, new CreateAccountRequest("Owned", "CHECKING"));
        var movement = movements.deposit(MAYA, a.id(), new AmountRequest("1.00", "Valid"));
        for (String sql : List.of("UPDATE history SET type='BAD'", "UPDATE history SET amount=0", "UPDATE history SET balance_after=-1", "UPDATE history SET description='<script>'", "UPDATE history SET user_id='00000000-0000-0000-0000-000000000000'"))
            assertThatThrownBy(() -> jdbc.update(sql)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO history SELECT ?,reference,account_id,user_id,type,amount,balance_after,description,created_at FROM history WHERE id=?", UUID.randomUUID(), movement.id())).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(get("", token).get("total").asInt()).isEqualTo(1);
    }
    /** Fetch a protected real HTTP page and assert successful status before decoding. */
    private JsonNode get(String query, String token) throws Exception {
        var response = request("GET", "/api/v1/history"+(query.isEmpty()?"":"?"+query), null, "Bearer "+token);
        assertThat(response.statusCode()).as(query).isEqualTo(200); return json(response);
    }
    /** Extract public row identities for stable tie-break assertions. */
    private List<String> ids(JsonNode page) { var ids = new ArrayList<String>(); page.get("items").forEach(item -> ids.add(item.get("id").asText())); return ids; }
    /** Encode literal search input without creating extra query parameters. */
    private static String encode(String text) { return URLEncoder.encode(text, StandardCharsets.UTF_8); }
}
