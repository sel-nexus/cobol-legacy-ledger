package com.moderndigitalbanking.accounts;

import com.moderndigitalbanking.ApiTestSupport;
import com.moderndigitalbanking.shared.ApiException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import static org.assertj.core.api.Assertions.*;

/** Exercise account business behavior against the real migrated PostgreSQL store. */
class AccountServiceTest extends ApiTestSupport {
    @Autowired AccountService service;
    @Autowired AccountRepository accounts;
    @Autowired PlatformTransactionManager transactions;

    @Test void createsBothProductsWithTrimmedNamesZeroFundsAndDistinctBoundedIds() {
        var checking = service.create(MAYA, new CreateAccountRequest(" Everyday ", "CHECKING"));
        var savings = service.create(MAYA, new CreateAccountRequest("S".repeat(30), "SAVINGS"));
        assertThat(checking.name()).isEqualTo("Everyday");
        assertThat(checking.balance()).isEqualTo("0.00");
        assertThat(checking.status()).isEqualTo("ACTIVE");
        assertThat(checking.currency()).isEqualTo("USD");
        assertThat(checking.id()).matches("[0-9]{1,10}").isNotEqualTo(savings.id());
        assertThat(service.detail(MAYA, checking.id())).isEqualTo(checking);
        assertThat(service.list(MAYA).items()).containsExactly(checking, savings);
    }

    @Test void rejectsEveryUnsafeNameAndUnsupportedProductWithoutWriting() {
        var invalid = java.util.Arrays.asList(null, new CreateAccountRequest(null, "CHECKING"),
                new CreateAccountRequest("", "CHECKING"), new CreateAccountRequest("   ", "CHECKING"),
                new CreateAccountRequest("x".repeat(31), "CHECKING"), new CreateAccountRequest("<b>name</b>", "CHECKING"),
                new CreateAccountRequest("bad\nname", "CHECKING"), new CreateAccountRequest("valid", null),
                new CreateAccountRequest("valid", ""), new CreateAccountRequest("valid", "checking"),
                new CreateAccountRequest("valid", "INVESTMENT"));
        for (var request : invalid) {
            assertThatThrownBy(() -> service.create(MAYA, request)).isInstanceOfSatisfying(ApiException.class,
                    ex -> assertThat(ex.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        assertThat(service.list(MAYA).items()).isEmpty();
    }

    @Test void hidesForeignAndMissingAccountsAndExcludesThemFromTotals() {
        var account = service.create(MAYA, new CreateAccountRequest("Owned", "SAVINGS"));
        UUID outsider = UUID.randomUUID();
        for (String id : List.of(account.id(), "missing")) {
            assertThatThrownBy(() -> service.detail(outsider, id)).isInstanceOfSatisfying(ApiException.class,
                    ex -> { assertThat(ex.status()).isEqualTo(HttpStatus.NOT_FOUND); assertThat(ex.getMessage()).isEqualTo("This account was not found."); });
        }
        assertThat(service.list(outsider).items()).isEmpty();
        assertThat(service.dashboard(outsider)).isEqualTo(new AccountService.Dashboard("0.00", 0, List.of(), List.of()));
    }

    @Test void totalsPersistedBalancesExactlyAcrossAllStatusesWithNoInventedActivity() {
        var a = service.create(MAYA, new CreateAccountRequest("Checking", "CHECKING"));
        var b = service.create(MAYA, new CreateAccountRequest("Reserve", "SAVINGS"));
        var c = service.create(MAYA, new CreateAccountRequest("Closed", "CHECKING"));
        jdbc.update("UPDATE accounts SET balance=10.10 WHERE id=?", a.id());
        jdbc.update("UPDATE accounts SET balance=20.20,status='FROZEN' WHERE id=?", b.id());
        jdbc.update("UPDATE accounts SET balance=0.03,status='CLOSED' WHERE id=?", c.id());
        var dashboard = service.dashboard(MAYA);
        assertThat(dashboard.totalBalance()).isEqualTo("30.33");
        assertThat(dashboard.accountCount()).isEqualTo(3);
        assertThat(dashboard.accounts()).extracting(AccountResponse::status).containsExactly("ACTIVE", "FROZEN", "CLOSED");
        assertThat(dashboard.recentActivity()).isEmpty();
        assertThat(service.dashboard(UUID.randomUUID()).totalBalance()).isEqualTo("0.00");
    }

    @Test void locksOnlyOwnedMatchesInStableOrderAndHandlesEmptyInput() {
        var a = service.create(MAYA, new CreateAccountRequest("A", "CHECKING"));
        var b = service.create(MAYA, new CreateAccountRequest("B", "SAVINGS"));
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            assertThat(accounts.lockOwnedOrdered(MAYA, List.of(b.id(), "missing", a.id())))
                    .extracting(AccountRepository.Account::id).isSorted().containsExactlyInAnyOrder(a.id(), b.id());
            assertThat(accounts.lockOwnedOrdered(UUID.randomUUID(), List.of(a.id()))).isEmpty();
            assertThat(accounts.lockOwnedOrdered(MAYA, List.of())).isEmpty();
        });
    }

    @Test void demoSeedIsIdempotentAndNeverResetsExistingCustomerState() {
        var disabled = new DemoAccounts(accounts, false);
        disabled.seed();
        assertThat(service.list(MAYA).items()).isEmpty();
        var seed = new DemoAccounts(accounts, true);
        seed.seed();
        assertThat(service.list(MAYA).items()).hasSize(3);
        var first = service.list(MAYA).items().getFirst();
        jdbc.update("UPDATE accounts SET balance=12.34,status='FROZEN',name='Renamed' WHERE id=?", first.id());
        seed.seed();
        assertThat(service.list(MAYA).items()).hasSize(3);
        assertThat(service.detail(MAYA, first.id()).name()).isEqualTo("Renamed");
        assertThat(service.detail(MAYA, first.id()).balance()).isEqualTo("12.34");
        assertThat(service.detail(MAYA, first.id()).status()).isEqualTo("FROZEN");
    }
}
