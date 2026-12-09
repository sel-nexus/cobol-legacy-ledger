package com.moderndigitalbanking.movement;

import com.moderndigitalbanking.ApiTestSupport;
import com.moderndigitalbanking.accounts.AccountRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.*;

/** Exercise real HTTP, PostgreSQL rollback, concurrency and schema constraints without database mocks. */
class MovementApiTest extends ApiTestSupport {
    @Autowired AccountRepository accounts;
    /** Create isolated owned account fixtures. */
    private String account(String balance) {
        String id = accounts.create(MAYA,"Funds","CHECKING").id();
        jdbc.update("UPDATE accounts SET balance=?::numeric WHERE id=?",balance,id);
        return id;
    }
    /** Read exact persisted balance after HTTP completes. */
    private String balance(String id) { return jdbc.queryForObject("SELECT balance::text FROM accounts WHERE id=?",String.class,id); }
    /** Send protected requests through the real listening server. */
    private java.net.http.HttpResponse<String> post(String path, Object body, String token) throws Exception {
        return request("POST",path,mapper.writeValueAsString(body),"Bearer " + token);
    }
    @Test void depositWithdrawalAndTransferReturn201StringMoneyAndRequeriedHistory() throws Exception {
        String a=account("0"),b=account("0"),token=loginToken();
        var deposit=post("/api/v1/accounts/"+a+"/deposit",Map.of("amount","125.35","description","Pay"),token);
        assertThat(deposit.statusCode()).isEqualTo(201);
        var d=json(deposit);
        assertThat(d.get("amount").isTextual()).isTrue();
        assertThat(d.get("balanceAfter").asText()).isEqualTo("125.35");
        assertThat(d.get("type").asText()).isEqualTo("DEPOSIT");
        assertThat(d.get("accountId").asText()).isEqualTo(a);
        assertThat(d.get("description").asText()).isEqualTo("Pay");
        assertThat(java.time.Instant.parse(d.get("createdAt").asText())).isNotNull();
        assertThat(jdbc.queryForObject("SELECT amount::text FROM history WHERE id=?::uuid",String.class,d.get("id").asText())).isEqualTo("125.35");
        var withdrawal=post("/api/v1/accounts/"+a+"/withdraw",Map.of("amount","25.35"),token);
        assertThat(withdrawal.statusCode()).isEqualTo(201);
        assertThat(json(withdrawal).get("type").asText()).isEqualTo("WITHDRAWAL");
        assertThat(json(withdrawal).get("description").asText()).isEmpty();
        assertThat(balance(a)).isEqualTo("100.00");
        var transfer=post("/api/v1/transfers",Map.of("sourceAccountId",a,"targetAccountId",b,"amount","100","description","Reserve"),token);
        assertThat(transfer.statusCode()).isEqualTo(201);
        assertThat(json(transfer).get("sourceBalance").asText()).isEqualTo(balance(a)).isEqualTo("0.00");
        assertThat(json(transfer).get("targetBalance").asText()).isEqualTo(balance(b)).isEqualTo("100.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history WHERE reference=?::uuid",Integer.class,json(transfer).get("reference").asText())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isEqualTo(4);
    }
    @Test void validatesAllEndpointBodiesAndRejectsMalformedTypesUnknownFieldsAndUnsafeTextUnchanged() throws Exception {
        String a=account("100"),b=account("0"),token=loginToken();
        for(String path:List.of("/api/v1/accounts/"+a+"/deposit","/api/v1/accounts/"+a+"/withdraw","/api/v1/transfers")) {
            String prefix=path.endsWith("transfers") ? "\"sourceAccountId\":\""+a+"\",\"targetAccountId\":\""+b+"\"," : "";
            for(String body:List.of("{}","{"+prefix+"\"amount\":null}","{"+prefix+"\"amount\":1}","{"+prefix+"\"amount\":true}","{"+prefix+"\"amount\":[]}","{"+prefix+"\"amount\":\"1\",\"extra\":1}","{"+prefix+"\"amount\":\"1\"} {}","{bad"))
                assertThat(request("POST",path,body,"Bearer "+token).statusCode()).as(body).isEqualTo(400);
            for(String amount:List.of("0","-0.00","-1","1.001","10000000000.00","1e2"," ","1;DROP"))
                assertThat(request("POST",path,"{"+prefix+"\"amount\":\""+amount+"\"}","Bearer "+token).statusCode()).as(amount).isEqualTo(400);
            for(String description:List.of("<script>alert(1)</script>","x".repeat(41),"bad\ntext")) {
                var body=new java.util.HashMap<String,String>(); body.put("amount","1"); body.put("description",description);
                if(path.endsWith("transfers")){body.put("sourceAccountId",a);body.put("targetAccountId",b);}
                assertThat(post(path,body,token).statusCode()).isEqualTo(400);
            }
        }
        assertThat(balance(a)).isEqualTo("100.00"); assertThat(balance(b)).isEqualTo("0.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isZero();
    }
    @Test void rejectsOwnershipMissingInactiveFundsCapacityAndLimitWithExplicitStatusAndNoWrites() throws Exception {
        String a=account("10"),b=account("9999999999.99"),token=loginToken();
        UUID outsider=UUID.randomUUID(); repository.seedUser(outsider,"Other","other@example.com",passwords.encode(PASSWORD));
        String foreign=accounts.create(outsider,"Foreign","CHECKING").id();
        for(String action:List.of("deposit","withdraw")) for(String id:List.of(foreign,"9999999999")) {
            var r=post("/api/v1/accounts/"+id+"/"+action,Map.of("amount","1"),token);
            assertThat(r.statusCode()).isEqualTo(404); assertThat(json(r).get("code").asText()).isEqualTo("NOT_FOUND");
        }
        for(String target:List.of(foreign,"9999999999")) assertThat(post("/api/v1/transfers",Map.of("sourceAccountId",a,"targetAccountId",target,"amount","1"),token).statusCode()).isEqualTo(404);
        assertThat(post("/api/v1/transfers",Map.of("sourceAccountId",a,"targetAccountId",a,"amount","1"),token).statusCode()).isEqualTo(409);
        for(String status:List.of("FROZEN","CLOSED")) {
            jdbc.update("UPDATE accounts SET status=? WHERE id=?",status,a);
            for(String action:List.of("deposit","withdraw")) assertThat(post("/api/v1/accounts/"+a+"/"+action,Map.of("amount","50001"),token).statusCode()).isEqualTo(409);
            var r=post("/api/v1/transfers",Map.of("sourceAccountId",a,"targetAccountId",b,"amount","11"),token);
            assertThat(r.statusCode()).isEqualTo(409); assertThat(json(r).get("code").asText()).isEqualTo("INACTIVE_ACCOUNT");
        }
        jdbc.update("UPDATE accounts SET status='ACTIVE' WHERE id=?",a);
        var nsf=post("/api/v1/accounts/"+a+"/withdraw",Map.of("amount","50001"),token);
        assertThat(nsf.statusCode()).isEqualTo(409); assertThat(json(nsf).get("code").asText()).isEqualTo("INSUFFICIENT_FUNDS");
        var cap=post("/api/v1/transfers",Map.of("sourceAccountId",a,"targetAccountId",b,"amount","1"),token);
        assertThat(cap.statusCode()).isEqualTo(409); assertThat(json(cap).get("code").asText()).isEqualTo("BALANCE_CAPACITY");
        assertThat(post("/api/v1/accounts/"+b+"/deposit",Map.of("amount","0.01"),token).statusCode()).isEqualTo(409);
        assertThat(balance(a)).isEqualTo("10.00"); assertThat(balance(b)).isEqualTo("9999999999.99");
        jdbc.update("UPDATE accounts SET balance=100000 WHERE id=?",a);
        var limit=post("/api/v1/accounts/"+a+"/withdraw",Map.of("amount","50000.01"),token);
        assertThat(limit.statusCode()).isEqualTo(409); assertThat(json(limit).get("code").asText()).isEqualTo("WITHDRAWAL_LIMIT");
        assertThat(balance(a)).isEqualTo("100000.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isZero();
    }
    @Test void withdrawalEqualityAndTransferAboveWithdrawalLimitPassThroughHttp() throws Exception {
        String a=account("160000"),b=account("0"),token=loginToken();
        for(int i=0;i<2;i++) {
            var result=post("/api/v1/accounts/"+a+"/withdraw",Map.of("amount","50000.00"),token);
            assertThat(result.statusCode()).isEqualTo(201);
            assertThat(json(result).get("balanceAfter").asText()).isEqualTo(balance(a));
        }
        var transfer=post("/api/v1/transfers",Map.of("sourceAccountId",a,"targetAccountId",b,"amount","60000.00"),token);
        assertThat(transfer.statusCode()).isEqualTo(201);
        assertThat(balance(a)).isEqualTo("0.00"); assertThat(balance(b)).isEqualTo("60000.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isEqualTo(4);
    }
    @Test void transferRequiresEachIdentifierAndStringFields() throws Exception {
        String a=account("10"),b=account("0"),token=loginToken();
        for(String field:List.of("sourceAccountId","targetAccountId","amount")) {
            var body=new java.util.HashMap<String,Object>(Map.of("sourceAccountId",a,"targetAccountId",b,"amount","1"));
            body.remove(field);
            assertThat(post("/api/v1/transfers",body,token).statusCode()).isEqualTo(400);
            body.put(field,1);
            assertThat(post("/api/v1/transfers",body,token).statusCode()).isEqualTo(400);
        }
        assertThat(post("/api/v1/accounts/"+a+"/deposit",Map.of("amount","1","description",123),token).statusCode()).isEqualTo(400);
        assertThat(balance(a)).isEqualTo("10.00"); assertThat(balance(b)).isEqualTo("0.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isZero();
    }
    @Test void requiresValidSessionOnEveryMovementEndpoint() throws Exception {
        String a=account("10"),b=account("0");
        for(String path:List.of("/api/v1/accounts/"+a+"/deposit","/api/v1/accounts/"+a+"/withdraw","/api/v1/transfers")) {
            String body=mapper.writeValueAsString(path.endsWith("transfers") ? Map.of("sourceAccountId",a,"targetAccountId",b,"amount","1") : Map.of("amount","1"));
            assertThat(request("POST",path,body).statusCode()).isEqualTo(401);
            assertThat(request("POST",path,body,"Bearer invalid").statusCode()).isEqualTo(401);
            String expired=loginToken(); jdbc.update("UPDATE sessions SET created_at=now()-interval '2 hours',expires_at=now()-interval '1 second'");
            assertThat(request("POST",path,body,"Bearer "+expired).statusCode()).isEqualTo(401);
        }
        assertThat(balance(a)).isEqualTo("10.00"); assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isZero();
    }
    @Test void deliberateSecondLegFailureRollsBackBothBalancesAndFirstHistoryLeg() throws Exception {
        String a=account("100"),b=account("5"),token=loginToken();
        jdbc.execute("CREATE OR REPLACE FUNCTION movement_test_fail() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.type='TRANSFER_IN' THEN RAISE EXCEPTION 'injected second leg failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER movement_test_failure BEFORE INSERT ON history FOR EACH ROW EXECUTE FUNCTION movement_test_fail()");
        try {
            var result=post("/api/v1/transfers",Map.of("sourceAccountId",a,"targetAccountId",b,"amount","20"),token);
            assertThat(result.statusCode()).isEqualTo(500);
            assertThat(json(result).get("code").asText()).isEqualTo("INTERNAL_ERROR");
            assertThat(result.body()).doesNotContain("injected","SQL","trigger");
            assertThat(balance(a)).isEqualTo("100.00"); assertThat(balance(b)).isEqualTo("5.00");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isZero();
        } finally { jdbc.execute("DROP TRIGGER movement_test_failure ON history"); jdbc.execute("DROP FUNCTION movement_test_fail()"); }
    }
    @Test void concurrentDebitsCannotOverdrawAndOppositeTransfersDoNotDeadlock() throws Exception {
        String a=account("100"),b=account("100"),token=loginToken();
        try(var pool=Executors.newFixedThreadPool(2)) {
            var gate=new CountDownLatch(1);
            var one=pool.submit(() -> {gate.await();return post("/api/v1/accounts/"+a+"/withdraw",Map.of("amount","80"),token).statusCode();});
            var two=pool.submit(() -> {gate.await();return post("/api/v1/accounts/"+a+"/withdraw",Map.of("amount","80"),token).statusCode();});
            gate.countDown(); assertThat(List.of(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
            assertThat(balance(a)).isEqualTo("20.00");
            var start=new CountDownLatch(1);
            var forward=pool.submit(() -> {start.await();return post("/api/v1/transfers",Map.of("sourceAccountId",a,"targetAccountId",b,"amount","10"),token).statusCode();});
            var reverse=pool.submit(() -> {start.await();return post("/api/v1/transfers",Map.of("sourceAccountId",b,"targetAccountId",a,"amount","10"),token).statusCode();});
            start.countDown(); assertThat(forward.get(15,TimeUnit.SECONDS)).isEqualTo(201); assertThat(reverse.get(15,TimeUnit.SECONDS)).isEqualTo(201);
            assertThat(balance(a)).isEqualTo("20.00"); assertThat(balance(b)).isEqualTo("100.00");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isEqualTo(5);
        }
    }
    @Test void historyEnforcesOwnerReferenceTypeAmountsDescriptionNullabilityAndCascade() {
        String a=account("0"); UUID reference=UUID.randomUUID();
        String sql="INSERT INTO history(id,reference,account_id,user_id,type,amount,balance_after,description) VALUES (?,?,?,?,?,?::numeric,?::numeric,?)";
        jdbc.update(sql,UUID.randomUUID(),reference,a,MAYA,"DEPOSIT","1","1","");
        assertThatThrownBy(() -> jdbc.update(sql,UUID.randomUUID(),reference,a,MAYA,"DEPOSIT","1","1","")).isInstanceOf(DataIntegrityViolationException.class);
        for(String type:List.of("UNKNOWN","")) assertThatThrownBy(() -> jdbc.update(sql,UUID.randomUUID(),UUID.randomUUID(),a,MAYA,type,"1","1","")).isInstanceOf(DataIntegrityViolationException.class);
        for(String amount:List.of("0","-1","10000000000")) assertThatThrownBy(() -> jdbc.update(sql,UUID.randomUUID(),UUID.randomUUID(),a,MAYA,"DEPOSIT",amount,"1","")).isInstanceOf(DataIntegrityViolationException.class);
        for(String balance:List.of("-1","10000000000")) assertThatThrownBy(() -> jdbc.update(sql,UUID.randomUUID(),UUID.randomUUID(),a,MAYA,"DEPOSIT","1",balance,"")).isInstanceOf(DataIntegrityViolationException.class);
        for(String description:List.of("<bad>","x".repeat(41))) assertThatThrownBy(() -> jdbc.update(sql,UUID.randomUUID(),UUID.randomUUID(),a,MAYA,"DEPOSIT","1","1",description)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(sql,UUID.randomUUID(),null,a,MAYA,"DEPOSIT","1","1","")).isInstanceOf(DataIntegrityViolationException.class);
        UUID other=UUID.randomUUID(); repository.seedUser(other,"Other","other@example.com",passwords.encode(PASSWORD));
        assertThatThrownBy(() -> jdbc.update(sql,UUID.randomUUID(),UUID.randomUUID(),a,other,"DEPOSIT","1","1","")).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("DELETE FROM accounts WHERE id=?",a);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM history",Integer.class)).isZero();
    }
}
