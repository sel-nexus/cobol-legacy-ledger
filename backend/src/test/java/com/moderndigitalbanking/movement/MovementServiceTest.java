package com.moderndigitalbanking.movement;

import com.moderndigitalbanking.ApiTestSupport;
import com.moderndigitalbanking.accounts.AccountRepository;
import com.moderndigitalbanking.accounts.DemoAccounts;
import com.moderndigitalbanking.shared.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/** Verify financial branches against real migrated PostgreSQL and authoritative re-queries. */
class MovementServiceTest extends ApiTestSupport {
    @Autowired MovementService service;
    @Autowired AccountRepository accounts;
    @Autowired PlatformTransactionManager transactions;
    /** Create a persisted account with funds used only by this isolated fixture. */
    private String account(String balance) {
        String id = accounts.create(MAYA, "Funds", "CHECKING").id();
        jdbc.update("UPDATE accounts SET balance=?::numeric WHERE id=?", balance, id);
        return id;
    }
    /** Re-query exact balance after a completed or rejected service transaction. */
    private String balance(String id) { return jdbc.queryForObject("SELECT balance::text FROM accounts WHERE id=?", String.class, id); }
    /** Verify the deliberate rejection category and status. */
    private void rejected(Runnable action, HttpStatus status, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                ex -> { assertThat(ex.status()).isEqualTo(status); assertThat(ex.code()).isEqualTo(code); });
    }
    @Test void depositsExactCentsIncludingMaximumAndWritesMatchingHistory() {
        String id = account("0");
        var result = service.deposit(MAYA, id, new AmountRequest("9999999999.99", "x".repeat(40)));
        assertThat(result.amount()).isEqualTo("9999999999.99");
        assertThat(result.type()).isEqualTo("DEPOSIT");
        assertThat(result.balanceAfter()).isEqualTo(balance(id));
        assertThat(jdbc.queryForObject("SELECT description FROM history WHERE id=?", String.class, result.id())).isEqualTo("x".repeat(40));
        rejected(() -> service.deposit(MAYA, id, new AmountRequest("0.01", null)), HttpStatus.CONFLICT, "BALANCE_CAPACITY");
        assertThat(balance(id)).isEqualTo("9999999999.99");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history", Integer.class)).isEqualTo(1);
    }
    @Test void rejectsMalformedSignedZeroExcessScaleOverflowAndUnsafeDescriptionUnchanged() {
        String id = account("10");
        for (String amount : new String[]{null,""," ","1e2","NaN","-0","-0.00","-1","+1","0","0.00","1.000",".01","1.","10000000000","9999999999.999","1;DROP"}) {
            rejected(() -> service.deposit(MAYA, id, new AmountRequest(amount, "")), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
            rejected(() -> service.withdraw(MAYA, id, new AmountRequest(amount, "")), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
        }
        rejected(() -> service.deposit(MAYA, id, null), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
        for (String text : new String[]{"x".repeat(41),"<script>","line\nfeed","bad\u007f"})
            rejected(() -> service.deposit(MAYA, id, new AmountRequest("1", text)), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
        assertThat(balance(id)).isEqualTo("10.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history", Integer.class)).isZero();
    }
    @Test void withdrawalPrecedenceAndEqualityArePerCallNotCumulative() {
        String id = account("100000");
        rejected(() -> service.withdraw(UUID.randomUUID(), id, new AmountRequest("50001", "")), HttpStatus.NOT_FOUND, "NOT_FOUND");
        rejected(() -> service.withdraw(MAYA, "missing", new AmountRequest("50001", "")), HttpStatus.NOT_FOUND, "NOT_FOUND");
        for (String status : new String[]{"FROZEN","CLOSED"}) {
            jdbc.update("UPDATE accounts SET status=? WHERE id=?", status, id);
            rejected(() -> service.withdraw(MAYA, id, new AmountRequest("100001", "")), HttpStatus.CONFLICT, "INACTIVE_ACCOUNT");
            rejected(() -> service.deposit(MAYA, id, new AmountRequest("1", "")), HttpStatus.CONFLICT, "INACTIVE_ACCOUNT");
        }
        jdbc.update("UPDATE accounts SET status='ACTIVE' WHERE id=?", id);
        rejected(() -> service.withdraw(MAYA, id, new AmountRequest("100001", "")), HttpStatus.CONFLICT, "INSUFFICIENT_FUNDS");
        rejected(() -> service.withdraw(MAYA, id, new AmountRequest("50000.01", "")), HttpStatus.CONFLICT, "WITHDRAWAL_LIMIT");
        assertThat(balance(id)).isEqualTo("100000.00");
        assertThat(service.withdraw(MAYA, id, new AmountRequest("50000", null)).balanceAfter()).isEqualTo("50000.00");
        assertThat(service.withdraw(MAYA, id, new AmountRequest("50000.00", "" )).balanceAfter()).isEqualTo("0.00");
        assertThat(balance(id)).isEqualTo("0.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history WHERE type='WITHDRAWAL'", Integer.class)).isEqualTo(2);
    }
    @Test void transfersAboveWithdrawalLimitAndAtSourceEqualityHaveTwoMatchingLegs() {
        String source = account("70000.25"), target = account("0");
        var result = service.transfer(MAYA, new TransferRequest(source, target, "70000.25", "Move savings"));
        assertThat(result.sourceBalance()).isEqualTo("0.00");
        assertThat(result.targetBalance()).isEqualTo("70000.25");
        assertThat(balance(source)).isEqualTo(result.sourceBalance());
        assertThat(balance(target)).isEqualTo(result.targetBalance());
        var legs = jdbc.queryForList("SELECT type,amount::text AS amount,description FROM history WHERE reference=? ORDER BY type", result.reference());
        assertThat(legs).hasSize(2);
        assertThat(legs).extracting(row -> row.get("type")).containsExactly("TRANSFER_IN", "TRANSFER_OUT");
        assertThat(legs).allSatisfy(row -> { assertThat(row.get("amount")).isEqualTo("70000.25"); assertThat(row.get("description")).isEqualTo("Move savings"); });
    }
    @Test void rejectsTransferMissingOwnershipSameInactiveInsufficientAndTargetCapacityUnchanged() {
        String source = account("10"), target = account("9999999999.99");
        rejected(() -> service.transfer(MAYA, null), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
        rejected(() -> service.transfer(MAYA, new TransferRequest(null,target,"1","")), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
        rejected(() -> service.transfer(MAYA, new TransferRequest(source,target,"1.001","")), HttpStatus.BAD_REQUEST, "VALIDATION_ERROR");
        rejected(() -> service.transfer(MAYA, new TransferRequest(source,source,"1","")), HttpStatus.CONFLICT, "SAME_ACCOUNT");
        rejected(() -> service.transfer(MAYA, new TransferRequest(source,"9999999999","1","")), HttpStatus.NOT_FOUND, "NOT_FOUND");
        rejected(() -> service.transfer(UUID.randomUUID(), new TransferRequest(source,target,"1","")), HttpStatus.NOT_FOUND, "NOT_FOUND");
        for (String id : new String[]{source,target}) {
            jdbc.update("UPDATE accounts SET status='FROZEN' WHERE id=?", id);
            rejected(() -> service.transfer(MAYA, new TransferRequest(source,target,"11","")), HttpStatus.CONFLICT, "INACTIVE_ACCOUNT");
            jdbc.update("UPDATE accounts SET status='ACTIVE' WHERE id=?", id);
        }
        rejected(() -> service.transfer(MAYA, new TransferRequest(source,target,"11","")), HttpStatus.CONFLICT, "INSUFFICIENT_FUNDS");
        rejected(() -> service.transfer(MAYA, new TransferRequest(source,target,"1","")), HttpStatus.CONFLICT, "BALANCE_CAPACITY");
        assertThat(balance(source)).isEqualTo("10.00");
        assertThat(balance(target)).isEqualTo("9999999999.99");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history", Integer.class)).isZero();
    }
    @Test void failedDemoSeedRollsBackMarkerAndAllSuccessfulEarlierMovements() {
        jdbc.update("DELETE FROM activity_seed_markers");
        repository.seedUser(UUID.fromString("f757bcd9-3828-4c06-8e58-5d49f82e28d8"), "Oliver Chen", "oliver@example.com", passwords.encode(PASSWORD));
        var demoAccounts = new DemoAccounts(accounts,true);
        demoAccounts.seed();
        jdbc.update("UPDATE accounts SET status='FROZEN' WHERE seed_key='maya-reserve'");
        var seed = new DemoActivity(demoAccounts,service,jdbc,true);
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> seed.seed()))
                .isInstanceOf(ApiException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM activity_seed_markers",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT sum(balance)::text FROM accounts",String.class)).isEqualTo("0.00");
    }
    @Test void demoServiceSeedIsUnevenIdempotentAndPreservesCustomerChanges() {
        jdbc.update("DELETE FROM activity_seed_markers");
        repository.seedUser(UUID.fromString("f757bcd9-3828-4c06-8e58-5d49f82e28d8"), "Oliver Chen", "oliver@example.com", passwords.encode(PASSWORD));
        var seed = new DemoActivity(new DemoAccounts(accounts,true),service,jdbc,true);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> seed.seed());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history", Integer.class)).isEqualTo(11);
        String id = jdbc.queryForObject("SELECT id FROM accounts WHERE seed_key='maya-everyday'",String.class);
        assertThat(balance(id)).isEqualTo("4172.33");
        service.withdraw(MAYA,id,new AmountRequest("1.00","Customer change"));
        new TransactionTemplate(transactions).executeWithoutResult(tx -> seed.seed());
        assertThat(balance(id)).isEqualTo("4171.33");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isEqualTo(12);
        new DemoActivity(new DemoAccounts(accounts,false),service,jdbc,false).seed();
    }
}
