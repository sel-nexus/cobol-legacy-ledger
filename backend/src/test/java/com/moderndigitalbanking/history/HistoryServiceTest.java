package com.moderndigitalbanking.history;

import com.moderndigitalbanking.ApiTestSupport;
import com.moderndigitalbanking.accounts.*;
import com.moderndigitalbanking.movement.*;
import com.moderndigitalbanking.shared.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import static org.assertj.core.api.Assertions.*;

/** Exercise filter and dashboard business branches against real PostgreSQL. */
class HistoryServiceTest extends ApiTestSupport {
    @Autowired HistoryService history;
    @Autowired AccountService accounts;
    @Autowired MovementService movements;
    @Test void searchesPersistedMovementsWithDefaultsAndExactDashboardActivity() {
        var a = accounts.create(MAYA, new CreateAccountRequest("Everyday", "CHECKING"));
        var b = accounts.create(MAYA, new CreateAccountRequest("Reserve", "SAVINGS"));
        movements.deposit(MAYA, a.id(), new AmountRequest("120.35", "Pay"));
        movements.withdraw(MAYA, a.id(), new AmountRequest("0.10", "Coffee"));
        movements.transfer(MAYA, new TransferRequest(a.id(), b.id(), "20.20", "Savings"));
        var page = history.search(MAYA, null, null, null, null, null, null, null);
        assertThat(page.total()).isEqualTo(4); assertThat(page.page()).isZero(); assertThat(page.size()).isEqualTo(20);
        assertThat(page.items()).extracting(HistoryResponse.Item::type).containsExactlyInAnyOrder("DEPOSIT", "WITHDRAWAL", "TRANSFER_IN", "TRANSFER_OUT");
        assertThat(history.search(MAYA, a.id(), "pay", "DEPOSIT", null, null, "0", "100").items()).hasSize(1);
        assertThat(history.search(MAYA, "", "", "", "", "", "0", "1").items()).hasSize(1);
        assertThat(history.search(MAYA, null, "missing", null, null, null, "1", "20").items()).isEmpty();
        var dashboard = accounts.dashboard(MAYA);
        assertThat(dashboard.totalBalance()).isEqualTo("120.25");
        assertThat(dashboard.recentActivity()).hasSize(4);
        assertThat(dashboard.recentActivity()).extracting(AccountService.RecentActivity::reference)
                .containsExactlyElementsOf(page.items().stream().map(HistoryResponse.Item::reference).toList());
        assertThat(accounts.dashboard(UUID.randomUUID()).recentActivity()).isEmpty();
        for (int i=0;i<4;i++) movements.deposit(MAYA, a.id(), new AmountRequest("1.01", "Extra"));
        assertThat(accounts.dashboard(MAYA).recentActivity()).hasSize(5);
        assertThat(accounts.dashboard(MAYA).totalBalance()).isEqualTo("124.29");
    }
    @Test void rejectsMalformedPagingSizesTypesDatesAndLongQueries() {
        for (String value : new String[]{"-1", "abc", "1.0", "", "2147483648", "99999999999"})
            assertBad(null, null, null, null, null, value, "20");
        for (String value : new String[]{"0", "101", "-1", "x", ""}) assertBad(null, null, null, null, null, "0", value);
        for (String value : new String[]{"deposit", "INVALID"}) assertBad(null, null, value, null, null, null, null);
        for (String value : new String[]{"2026-02-30", "2026-4-01", "2026-04-01T00:00:00Z", "0000-01-01", "10000-01-01"}) {
            assertBad(null, null, null, value, null, null, null); assertBad(null, null, null, null, value, null, null);
        }
        assertBad(null, null, null, "2026-04-02", "2026-04-01", null, null);
        assertThat(history.search(MAYA, null, null, null, "9999-12-31", "9999-12-31", null, null).items()).isEmpty();
        assertBad(null, "x".repeat(101), null, null, null, null, null);
        assertThat(history.search(MAYA, null, "x".repeat(100), null, "2026-04-01", "2026-04-01", "2147483647", "100").items()).isEmpty();
    }
    @Test void hidesForeignAndMissingAccountFiltersIdentically() {
        var a = accounts.create(MAYA, new CreateAccountRequest("Owned", "SAVINGS"));
        for (String id : new String[]{a.id(), "missing", "' OR 1=1--"})
            assertThatThrownBy(() -> history.search(UUID.randomUUID(), id, null, null, null, null, null, null))
                .isInstanceOfSatisfying(ApiException.class, ex -> { assertThat(ex.status()).isEqualTo(HttpStatus.NOT_FOUND); assertThat(ex.getMessage()).isEqualTo("This account was not found."); });
    }
    /** Assert a safe validation outcome without replacing persistence with mocks. */
    private void assertBad(String account, String q, String type, String from, String to, String page, String size) {
        assertThatThrownBy(() -> history.search(MAYA, account, q, type, from, to, page, size))
            .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
