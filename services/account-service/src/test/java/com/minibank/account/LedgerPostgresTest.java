package com.minibank.account;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import com.minibank.foundation.CustomerIdentityResolver;
import com.minibank.security.testing.JwtFixture;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @Testcontainers @SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
@Import(LedgerPostgresTest.Keys.class)
class LedgerPostgresTest {
    @Container static final PostgreSQLContainer DB = new PostgreSQLContainer("postgres:17.6-alpine")
            .withDatabaseName("ledger_test").withUsername("test").withPassword(UUID.randomUUID().toString());
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",DB::getJdbcUrl); r.add("spring.datasource.username",DB::getUsername); r.add("spring.datasource.password",DB::getPassword);
    }
    @TestConfiguration static class Keys { @Bean @Primary JwtDecoder fixtureDecoder() { return JwtFixture.decoder("account-service"); } }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountRepository accounts;
    @Autowired PostingTransaction postings;
    @Autowired org.springframework.transaction.PlatformTransactionManager manager;
    @MockitoBean CustomerIdentityResolver identities;
    @BeforeEach void reset() {
        jdbc.execute("DROP TRIGGER IF EXISTS reject_credit ON ledger_entries");
        jdbc.execute("DROP TRIGGER IF EXISTS reject_deposit_liability_credit ON deposit_liability_entries");
        jdbc.execute("TRUNCATE deposit_liability_entries,deposit_liabilities,deposit_funding_intents,loan_disbursement_intents,transfer_posting_intents,ledger_entries,account_operations,accounts RESTART IDENTITY CASCADE");
        org.mockito.Mockito.when(identities.resolve(org.mockito.ArgumentMatchers.anyString())).thenAnswer(c->JwtFixture.customerId(c.getArgument(0)));
    }
    String bearer(String token) { return "Bearer " + token; }
    String service(String caller,String scope) { return bearer(JwtFixture.service(caller,"account-service",Set.of(scope))); }
    String customer(String owner) { return bearer(JwtFixture.customer(owner)); }
    Account account(String owner,String funds) {
        long n = jdbc.queryForObject("select nextval('account_number_seq')",Long.class);
        var a=accounts.saveAndFlush(new Account(new CreateAccountRequest("AZN"),owner,JwtFixture.customerId(owner),"MB%016d".formatted(n)));
        if (new BigDecimal(funds).signum()>0) postings.execute(new PostingCommand(UUID.randomUUID(),"test-seed:"+a.getId(),a.getId(),OperationType.DEV_INITIALIZATION,null,a.getId(),
                new BigDecimal(funds),"AZN","Test opening funds","test-seed","development",null,JwtFixture.customerId(owner)));
        return a;
    }
    BigDecimal balance(UUID id) { return jdbc.queryForObject("select balance from accounts where id=?",BigDecimal.class,id); }
    long count(String table) { return jdbc.queryForObject("select count(*) from " + table,Long.class); }
    TransferPostingRequest transfer(Account from,Account to,String amount) {
        return new TransferPostingRequest(UUID.randomUUID(),UUID.randomUUID(),from.getId(),to.getId(),new BigDecimal(amount),"AZN","Customer transfer");
    }
    org.springframework.test.web.servlet.ResultActions postTransfer(TransferPostingRequest r,String key,String owner) throws Exception {
        return mvc.perform(post("/internal/v1/account-operations/transfers").header("Authorization",service("transfer-service","internal:accounts:transfers:post"))
                .header(DelegatedCustomer.HEADER,customer(owner)).header("Idempotency-Key",key).contentType("application/json").content(mapper.writeValueAsString(r)));
    }
    @Test void postsDebitCreditAndPagedHistoryAtomically() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"12.34");
        postTransfer(r,"transfer-1","alice").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED")).andExpect(jsonPath("$.entries.length()").value(2));
        assertEquals(new BigDecimal("87.66"),balance(a.getId()));assertEquals(new BigDecimal("12.34"),balance(b.getId()));
        mvc.perform(get("/api/v1/accounts/"+a.getId()+"/transactions?page=0&size=1").header("Authorization",customer("alice")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/v1/accounts/"+a.getId()+"/transactions").header("Authorization",customer("bob"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/accounts/"+a.getId()+"/transactions?size=101").header("Authorization",customer("alice"))).andExpect(status().isBadRequest());
        reconciles();
    }
    @Test void duplicateReturnsOriginalSnapshotEvenAfterOtherPostings() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"10.00");
        String original=postTransfer(r,"duplicate","alice").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        postTransfer(transfer(a,b,"5.00"),"later","alice").andExpect(status().isOk());
        String replay=postTransfer(r,"duplicate","alice").andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(original,replay);assertEquals(new BigDecimal("85.00"),balance(a.getId()));assertEquals(3,count("account_operations"));reconciles();
    }
    @Test void changedPayloadIdKeyOrBusinessReferenceCannotDoublePost() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"10.00");
        postTransfer(r,"once","alice").andExpect(status().isOk());
        postTransfer(new TransferPostingRequest(r.operationId(),r.transferId(),a.getId(),b.getId(),new BigDecimal("11.00"),"AZN","Customer transfer"),"once","alice")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        postTransfer(r,"different-key","alice").andExpect(status().isConflict());
        postTransfer(new TransferPostingRequest(UUID.randomUUID(),r.transferId(),a.getId(),b.getId(),r.amount(),"AZN",r.description()),"another","alice")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPERATION_REFERENCE_CONFLICT"));
        assertEquals(new BigDecimal("90.00"),balance(a.getId()));reconciles();
    }
    @Test void concurrentDebitsCannotOverdrawOrLoseUpdates() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");
        var results=parallel(8,i->postTransfer(transfer(a,b,"30.00"),"parallel-"+i,"alice").andReturn().getResponse().getStatus());
        assertEquals(3,results.stream().filter(s->s==200).count());assertEquals(5,results.stream().filter(s->s==409).count());
        assertEquals(new BigDecimal("10.00"),balance(a.getId()));assertEquals(new BigDecimal("90.00"),balance(b.getId()));reconciles();
    }
    @Test void opposingTransfersUseConsistentLockOrder() throws Exception {
        var a=account("alice","100.00");var b=account("bob","100.00");
        var results=parallel(12,i->postTransfer(i%2==0?transfer(a,b,"1.00"):transfer(b,a,"1.00"),"opposing-"+i,i%2==0?"alice":"bob").andReturn().getResponse().getStatus());
        assertTrue(results.stream().allMatch(s->s==200),results.toString());assertEquals(new BigDecimal("100.00"),balance(a.getId()));assertEquals(new BigDecimal("100.00"),balance(b.getId()));reconciles();
    }
    @Test void simultaneousDuplicateRequestsProduceOnePosting() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"10.00");
        var results=parallel(6,i->postTransfer(r,"same-key","alice").andReturn().getResponse().getStatus());
        assertTrue(results.stream().allMatch(s->s==200),results.toString());assertEquals(2,count("account_operations"));assertEquals(3,count("ledger_entries"));
        assertEquals(new BigDecimal("90.00"),balance(a.getId()));reconciles();
    }
    @Test void failureOnSecondLedgerWriteRollsBackEverything() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"10.00");
        jdbc.execute("CREATE OR REPLACE FUNCTION mb_test_reject_credit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.direction='CREDIT' THEN RAISE EXCEPTION 'Injected credit failure' USING ERRCODE='23514'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER reject_credit BEFORE INSERT ON ledger_entries FOR EACH ROW EXECUTE FUNCTION mb_test_reject_credit()");
        postTransfer(r,"rollback","alice").andExpect(status().isConflict());
        assertEquals(new BigDecimal("100.00"),balance(a.getId()));assertEquals(Money.ZERO,balance(b.getId()));assertEquals(1,count("account_operations"));assertEquals(1,count("ledger_entries"));
        jdbc.execute("DROP TRIGGER reject_credit ON ledger_entries");
        postTransfer(r,"rollback","alice").andExpect(status().isOk());reconciles();
    }
    @Test void postgresRejectsBalanceTamperingAndPostedRecordMutation() {
        var a=account("alice","100.00");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("update accounts set balance=balance+1 where id=?",a.getId()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("update ledger_entries set description='changed' where account_id=?",a.getId()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("delete from ledger_entries where account_id=?",a.getId()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("update account_operations set status='POSTED'"));
        assertEquals(new BigDecimal("100.00"),balance(a.getId()));reconciles();
    }
    @Test void postgresRejectsIncompleteOperationAtCommit() {
        var a=account("alice","0.00");
        assertThrows(RuntimeException.class,()->new TransactionTemplate(manager).execute(status->{
            jdbc.update("insert into account_operations(id,idempotency_key,type,status,reference_id,request_hash,caller,actor_subject,destination_account_id,amount,currency,description,destination_balance,created_at) values (?,?,'LOAN_DISBURSEMENT','POSTED',?,'hash','loan-service','service:loan-service',?,1,'AZN','Missing ledger',1,CURRENT_TIMESTAMP)",UUID.randomUUID(),"incomplete",UUID.randomUUID(),a.getId());return null;
        }));
        assertEquals(0,count("account_operations"));assertEquals(Money.ZERO,balance(a.getId()));
    }
    @Test void rejectsInvalidAmountsUnsupportedCurrencyInactiveAndInsufficientFunds() throws Exception {
        var a=account("alice","1.00");var b=account("bob","0.00");
        postTransfer(transfer(a,b,"2.00"),"insufficient","alice").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));
        for(String amount:List.of("0.00","-1.00","0.001","1.230")) postTransfer(transfer(a,b,amount),"amount-"+UUID.randomUUID(),"alice").andExpect(status().isBadRequest());
        var r=transfer(a,b,"0.01");
        postTransfer(new TransferPostingRequest(r.operationId(),r.transferId(),a.getId(),b.getId(),r.amount(),"USD",r.description()),"usd","alice")
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("UNSUPPORTED_CURRENCY"));
        jdbc.update("update accounts set status='BLOCKED' where id=?",b.getId());
        postTransfer(r,"inactive","alice").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_INACTIVE"));reconciles();
    }
    @Test void moneyCannotOverflowRecipientBalance() throws Exception {
        var a=account("alice","1.00");var b=account("bob",Money.MAX.toPlainString());
        postTransfer(transfer(a,b,"0.01"),"overflow","alice").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BALANCE_LIMIT_EXCEEDED"));
        assertEquals(new BigDecimal("1.00"),balance(a.getId()));reconciles();
    }
    @Test void transferRequiresScopedServiceAndVerifiedOwnerDelegation() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"1.00");String body=mapper.writeValueAsString(r);
        mvc.perform(post("/internal/v1/account-operations/transfers").header("Authorization",customer("alice")).header("Idempotency-Key","human").contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/internal/v1/account-operations/transfers").header("Authorization",service("loan-service","internal:accounts:transfers:post")).header("Idempotency-Key","wrong-client").contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/internal/v1/account-operations/transfers").header("Authorization",service("transfer-service","internal:accounts:transfers:post")).header("Idempotency-Key","no-proof").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        postTransfer(r,"stolen-account","bob").andExpect(status().isNotFound());
        mvc.perform(get("/internal/v1/accounts/"+a.getId()+"/ownership?customerId="+JwtFixture.customerId("alice"))
                .header("Authorization",service("card-service","internal:accounts:ownership")).header(DelegatedCustomer.HEADER,customer("bob"))).andExpect(status().isBadRequest());
        assertEquals(new BigDecimal("100.00"),balance(a.getId()));
    }
    @Test void loanCreditAndDepositDebitAreScopedIdempotentExternalSubledgerFlows() throws Exception {
        var a=account("alice","0.00");UUID loan=UUID.randomUUID();UUID loanOp=UUID.randomUUID();
        String loanBody=mapper.writeValueAsString(new LoanDisbursementRequest(loanOp,loan,a.getId(),new BigDecimal("50.00"),"AZN","Approved loan"));
        for(int i=0;i<2;i++)mvc.perform(post("/internal/v1/account-operations/loan-disbursements").header("Authorization",service("loan-service","internal:accounts:loans:disburse"))
                .header("Idempotency-Key","loan-once").contentType("application/json").content(loanBody)).andExpect(status().isOk());
        assertEquals(new BigDecimal("50.00"),balance(a.getId()));
        String deposit=mapper.writeValueAsString(new DepositFundingRequest(UUID.randomUUID(),UUID.randomUUID(),a.getId(),new BigDecimal("20.00"),"AZN","Fund deposit"));
        mvc.perform(post("/internal/v1/account-operations/deposit-fundings").header("Authorization",service("deposit-service","internal:accounts:deposits:fund"))
                .header(DelegatedCustomer.HEADER,customer("alice")).header("Idempotency-Key","deposit").contentType("application/json").content(deposit)).andExpect(status().isOk());
        assertEquals(new BigDecimal("30.00"),balance(a.getId()));
        assertEquals(1,count("deposit_liabilities"));assertEquals(1,count("deposit_liability_entries"));
        mvc.perform(get("/internal/v1/account-operations/"+loanOp).header("Authorization",service("loan-service","internal:accounts:operations:read"))).andExpect(status().isOk());
        mvc.perform(get("/internal/v1/account-operations/"+loanOp).header("Authorization",service("transfer-service","internal:accounts:operations:read"))).andExpect(status().isNotFound());reconciles();
    }
    @Test void depositFundingReceiptProvesBalancedLiabilityAndSupportsTokenFreeReplay() throws Exception {
        var a=account("alice","100.00");var request=new DepositFundingRequest(UUID.randomUUID(),UUID.randomUUID(),a.getId(),new BigDecimal("25.00"),"AZN","Deposit funding");
        String body=mapper.writeValueAsString(request);
        mvc.perform(post("/internal/v1/account-operations/deposit-fundings").header("Authorization",service("deposit-service","internal:accounts:deposits:fund"))
                .header(DelegatedCustomer.HEADER,customer("alice")).header("Idempotency-Key","deposit:"+request.depositId()).contentType("application/json").content(body)).andExpect(status().isOk());
        mvc.perform(post("/internal/v1/account-operations/deposit-fundings").header("Authorization",service("deposit-service","internal:accounts:deposits:fund"))
                .header("Idempotency-Key","deposit:"+request.depositId()).contentType("application/json").content(body)).andExpect(status().isOk());
        mvc.perform(get("/internal/v1/account-operations/deposit-fundings/"+request.operationId()+"/outcome")
                .header("Authorization",service("deposit-service","internal:accounts:operations:read")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"))
                .andExpect(jsonPath("$.liabilityCredit.direction").value("CREDIT"))
                .andExpect(jsonPath("$.liabilityCredit.amount").value("25.00"));
        assertEquals(new BigDecimal("75.00"),balance(a.getId()));assertEquals(1,count("deposit_liabilities"));assertEquals(1,count("deposit_liability_entries"));
        assertEquals(new BigDecimal("25.00"),jdbc.queryForObject("select amount from deposit_liability_entries",BigDecimal.class));
        reconciles();
    }
    @Test void depositLiabilityWriteFailureRollsBackCurrentAccountDebit() throws Exception {
        var a=account("alice","100.00");var request=new DepositFundingRequest(UUID.randomUUID(),UUID.randomUUID(),a.getId(),new BigDecimal("25.00"),"AZN","Deposit funding");
        jdbc.execute("CREATE OR REPLACE FUNCTION mb_test_reject_deposit_credit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'Injected liability credit failure' USING ERRCODE='23514'; END $$");
        jdbc.execute("CREATE TRIGGER reject_deposit_liability_credit BEFORE INSERT ON deposit_liability_entries FOR EACH ROW EXECUTE FUNCTION mb_test_reject_deposit_credit()");
        String body=mapper.writeValueAsString(request);
        mvc.perform(post("/internal/v1/account-operations/deposit-fundings").header("Authorization",service("deposit-service","internal:accounts:deposits:fund"))
                .header(DelegatedCustomer.HEADER,customer("alice")).header("Idempotency-Key","deposit:"+request.depositId()).contentType("application/json").content(body)).andExpect(status().isConflict());
        assertEquals(new BigDecimal("100.00"),balance(a.getId()));assertEquals(0,count("deposit_liabilities"));assertEquals(0,count("deposit_liability_entries"));
        jdbc.execute("DROP TRIGGER reject_deposit_liability_credit ON deposit_liability_entries");
        mvc.perform(post("/internal/v1/account-operations/deposit-fundings").header("Authorization",service("deposit-service","internal:accounts:deposits:fund"))
                .header("Idempotency-Key","deposit:"+request.depositId()).contentType("application/json").content(body)).andExpect(status().isOk());
        assertEquals(new BigDecimal("75.00"),balance(a.getId()));reconciles();
    }
    @Test void publicClientsCannotSetBalancesOrInvokePostingApi() throws Exception {
        mvc.perform(post("/api/v1/accounts").header("Authorization",customer("alice")).contentType("application/json").content("{\"currency\":\"AZN\",\"balance\":1000}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/internal/v1/account-operations/loan-disbursements").header("Authorization",customer("alice")).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
    }
    @Test void migratesPositiveLegacyBalancesWithExplicitOpeningEntries() throws Exception {
        try(var connection=java.sql.DriverManager.getConnection(DB.getJdbcUrl(),DB.getUsername(),DB.getPassword())) {
            connection.createStatement().execute("CREATE SCHEMA ledger_upgrade");connection.setSchema("ledger_upgrade");
            var database=liquibase.database.DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new liquibase.database.jvm.JdbcConnection(connection));
            database.setDefaultSchemaName("ledger_upgrade");database.setLiquibaseSchemaName("ledger_upgrade");
            var migration=new liquibase.Liquibase("db/changelog/db.changelog-master.yaml",new liquibase.resource.ClassLoaderResourceAccessor(),database);
            migration.update(1,new liquibase.Contexts(),new liquibase.LabelExpression());
            connection.createStatement().execute("INSERT INTO accounts(id,owner_subject,created_at,currency,balance) VALUES ('11111111-1111-4111-8111-111111111111','legacy-subject',CURRENT_TIMESTAMP,'AZN',123.45)");connection.commit();
            migration.update(new liquibase.Contexts(),new liquibase.LabelExpression());
            var row=connection.createStatement().executeQuery("SELECT a.balance,e.amount,o.type FROM accounts a JOIN ledger_entries e ON e.account_id=a.id JOIN account_operations o ON o.id=e.operation_id");
            assertTrue(row.next());assertEquals(new BigDecimal("123.45"),row.getBigDecimal(1));assertEquals(row.getBigDecimal(1),row.getBigDecimal(2));assertEquals("MIGRATION_OPENING",row.getString(3));assertFalse(row.next());
        }
    }
    void reconciles() {
        assertEquals(0,jdbc.queryForObject("select count(*) from accounts a where a.balance <> coalesce((select sum(case direction when 'CREDIT' then amount else -amount end) from ledger_entries e where e.account_id=a.id),0)",Integer.class));
    }
    interface Task { int run(int index) throws Exception; }
    List<Integer> parallel(int n,Task task) throws Exception {
        try(var executor=Executors.newFixedThreadPool(n)) {
            var gate=new CountDownLatch(1);var futures=new ArrayList<Future<Integer>>();
            for(int i=0;i<n;i++){final int k=i;futures.add(executor.submit(()->{gate.await();return task.run(k);}));}gate.countDown();
            var result=new ArrayList<Integer>();for(var future:futures)result.add(future.get(45,TimeUnit.SECONDS));return result;
        }
    }
    @Test void durableAuthorizationAllowsExactRetryWithoutCustomerToken() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"10.00");
        jdbc.execute("CREATE OR REPLACE FUNCTION mb_test_reject_credit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.direction='CREDIT' THEN RAISE EXCEPTION 'Injected credit failure' USING ERRCODE='23514'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER reject_credit BEFORE INSERT ON ledger_entries FOR EACH ROW EXECUTE FUNCTION mb_test_reject_credit()");
        postTransfer(r,"authorized-recovery","alice").andExpect(status().isConflict());
        String outcome="/internal/v1/account-operations/transfers/"+r.operationId()+"/outcome";
        mvc.perform(get(outcome).header("Authorization",service("transfer-service","internal:accounts:operations:read")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AUTHORIZED"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,() -> jdbc.update("update transfer_posting_intents set status='POSTED',finalized_at=CURRENT_TIMESTAMP where operation_id=?",r.operationId()));
        jdbc.execute("DROP TRIGGER reject_credit ON ledger_entries");
        mvc.perform(post("/internal/v1/account-operations/transfers").header("Authorization",service("transfer-service","internal:accounts:transfers:post"))
                .header("Idempotency-Key","authorized-recovery").contentType("application/json").content(mapper.writeValueAsString(r)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        assertEquals(new BigDecimal("90.00"),balance(a.getId()));assertEquals(new BigDecimal("10.00"),balance(b.getId()));reconciles();
        mvc.perform(get(outcome).header("Authorization",service("transfer-service","internal:accounts:operations:read")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,() -> jdbc.update("update transfer_posting_intents set amount=11 where operation_id=?",r.operationId()));
    }
    org.springframework.test.web.servlet.ResultActions expire(TransferPostingRequest r,String key) throws Exception {
        return mvc.perform(post("/internal/v1/account-operations/transfers/expire").header("Authorization",service("transfer-service","internal:accounts:transfers:post"))
                .header("Idempotency-Key",key).contentType("application/json").content(mapper.writeValueAsString(r)));
    }
    @Test void expiredAuthorizationIsTerminalAndNeverOverridesAPosting() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"10.00");
        for(int i=0;i<2;i++) expire(r,"expired").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED")).andExpect(jsonPath("$.errorCode").value("AUTHORIZATION_EXPIRED"));
        postTransfer(r,"expired","alice").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("AUTHORIZATION_EXPIRED"));
        assertEquals(new BigDecimal("100.00"),balance(a.getId()));
        var posted=transfer(a,b,"5.00");postTransfer(posted,"posted","alice").andExpect(status().isOk());
        expire(posted,"posted").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
        assertEquals(new BigDecimal("95.00"),balance(a.getId()));reconciles();
    }
    @Test void expiryRacingCustomerAuthorizationHasOneOutcome() throws Exception {
        var a=account("alice","100.00");var b=account("bob","0.00");var r=transfer(a,b,"10.00");
        parallel(6,i->(i%2==0?postTransfer(r,"expiry-race","alice"):expire(r,"expiry-race")).andReturn().getResponse().getStatus());
        String outcome=jdbc.queryForObject("select status from transfer_posting_intents where operation_id=?",String.class,r.operationId());
        assertTrue(Set.of("POSTED","REJECTED").contains(outcome),outcome);
        assertEquals(new BigDecimal(outcome.equals("POSTED")?"90.00":"100.00"),balance(a.getId()));reconciles();
    }
    @Test void insufficientFundsReceiptCannotLaterTurnIntoAnUnexpectedDebit() throws Exception {
        var a=account("alice","1.00");var b=account("bob","0.00");var r=transfer(a,b,"2.00");
        postTransfer(r,"terminal-reject","alice").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));
        postings.execute(new PostingCommand(UUID.randomUUID(),"test-refill",UUID.randomUUID(),OperationType.LOAN_DISBURSEMENT,null,a.getId(),new BigDecimal("10.00"),"AZN","Test later credit","loan-service","service:loan-service",null,JwtFixture.customerId("alice")));
        mvc.perform(post("/internal/v1/account-operations/transfers").header("Authorization",service("transfer-service","internal:accounts:transfers:post"))
                .header("Idempotency-Key","terminal-reject").contentType("application/json").content(mapper.writeValueAsString(r)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_FUNDS"));
        assertEquals(new BigDecimal("11.00"),balance(a.getId()));assertEquals(Money.ZERO,balance(b.getId()));
        mvc.perform(get("/internal/v1/account-operations/transfers/"+r.operationId()+"/outcome").header("Authorization",service("transfer-service","internal:accounts:operations:read")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));reconciles();
    }

    @Test void loanDisbursementReceiptRecoversRollbackAndRejectionIsTerminal() throws Exception {
        var account=account("alice","0.00");var request=new LoanDisbursementRequest(UUID.randomUUID(),UUID.randomUUID(),account.getId(),new BigDecimal("100.00"),"AZN","Approved application");
        jdbc.execute("CREATE OR REPLACE FUNCTION mb_test_reject_credit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.direction='CREDIT' THEN RAISE EXCEPTION 'Injected credit failure' USING ERRCODE='23514'; END IF; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER reject_credit BEFORE INSERT ON ledger_entries FOR EACH ROW EXECUTE FUNCTION mb_test_reject_credit()");
        String body=mapper.writeValueAsString(request),path="/internal/v1/account-operations/loan-disbursements";
        mvc.perform(post(path).header("Authorization",service("loan-service","internal:accounts:loans:disburse")).header("Idempotency-Key","loan-recovery").contentType("application/json").content(body)).andExpect(status().isConflict());
        mvc.perform(get(path+"/"+request.operationId()+"/outcome").header("Authorization",service("loan-service","internal:accounts:operations:read")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AUTHORIZED"));
        jdbc.execute("DROP TRIGGER reject_credit ON ledger_entries");
        for(int i=0;i<2;i++) mvc.perform(post(path).header("Authorization",service("loan-service","internal:accounts:loans:disburse")).header("Idempotency-Key","loan-recovery").contentType("application/json").content(body)).andExpect(status().isOk());
        assertEquals(new BigDecimal("100.00"),balance(account.getId()));
        var rejected=new LoanDisbursementRequest(UUID.randomUUID(),UUID.randomUUID(),account.getId(),new BigDecimal("10.00"),"AZN","Second approved application");
        jdbc.update("update accounts set status='BLOCKED' where id=?",account.getId());
        mvc.perform(post(path).header("Authorization",service("loan-service","internal:accounts:loans:disburse")).header("Idempotency-Key","loan-rejected").contentType("application/json").content(mapper.writeValueAsString(rejected))).andExpect(status().isConflict());
        jdbc.update("update accounts set status='ACTIVE' where id=?",account.getId());
        mvc.perform(post(path).header("Authorization",service("loan-service","internal:accounts:loans:disburse")).header("Idempotency-Key","loan-rejected").contentType("application/json").content(mapper.writeValueAsString(rejected))).andExpect(status().isConflict());
        assertEquals(new BigDecimal("100.00"),balance(account.getId()));reconciles();
    }

}
