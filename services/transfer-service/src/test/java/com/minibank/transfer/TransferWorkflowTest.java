package com.minibank.transfer;

import java.util.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.security.oauth2.jwt.Jwt;
import com.minibank.foundation.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Real JPA transactions and outbox with an explicitly simulated account transport. */
@SpringJUnitConfig(TransferWorkflowTest.Config.class)
class TransferWorkflowTest {
    static final UUID CUSTOMER=UUID.nameUUIDFromBytes("alice".getBytes(StandardCharsets.UTF_8));
    public static class SnakeCase extends org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl {
        @Override public org.hibernate.boot.model.naming.Identifier toPhysicalColumnName(org.hibernate.boot.model.naming.Identifier name,org.hibernate.engine.jdbc.env.spi.JdbcEnvironment environment) {
            return org.hibernate.boot.model.naming.Identifier.toIdentifier(name.getText().replaceAll("([a-z0-9])([A-Z])","$1_$2").toLowerCase(java.util.Locale.ROOT),name.isQuoted());
        }
    }
    @org.springframework.boot.test.context.TestConfiguration @EnableTransactionManagement @EnableJpaRepositories(basePackageClasses=TransferRepository.class)
    static class Config {
        @Bean DataSource dataSource() throws Exception {
            // H2 binds CHECK constraints to the session that created them, so the migrating connection must stay pooled.
            var ds=new com.zaxxer.hikari.HikariDataSource();ds.setJdbcUrl("jdbc:h2:mem:transfer-workflow;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
            try(var connection=ds.getConnection()) {
                var database=liquibase.database.DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new liquibase.database.jvm.JdbcConnection(connection));
                new liquibase.Liquibase("db/changelog/db.changelog-master.yaml",new liquibase.resource.ClassLoaderResourceAccessor(),database).update(new liquibase.Contexts(),new liquibase.LabelExpression());
            }
            return ds;
        }
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var f=new LocalContainerEntityManagerFactoryBean();f.setDataSource(ds);f.setPackagesToScan("com.minibank.transfer");f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            f.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.physical_naming_strategy",SnakeCase.class.getName()));return f;
        }
        @Bean JpaTransactionManager transactionManager(jakarta.persistence.EntityManagerFactory f) { return new JpaTransactionManager(f); }
        @Bean JdbcTemplate jdbc(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean CustomerIdentityResolver identities() { return subject -> CUSTOMER; }
        @Bean CustomerAccess customers(CustomerIdentityResolver resolver) { return new CustomerAccess(resolver); }
        @Bean AccountOwnershipClient ownership() { return id -> {}; }
        @Bean FakeAccount account() { return new FakeAccount(); }
        @Bean FailingOutbox outbox(JdbcTemplate jdbc) { return new FailingOutbox(jdbc); }
        @Bean TransferTransactions transactions(TransferRepository r,JdbcTemplate j,FailingOutbox out) { return new TransferTransactions(r,j,out); }
        @Bean TransferProcessor processor(TransferTransactions t,FakeAccount a) { return new TransferProcessor(t,a,java.time.Duration.ofMinutes(15)); }
        @Bean TransferService service(TransferRepository r,CustomerAccess c,AccountOwnershipClient o,TransferTransactions t,TransferProcessor p) { return new TransferService(r,c,o,t,p); }
    }
    static class FailingOutbox extends TransferOutbox {
        boolean fail;
        FailingOutbox(JdbcTemplate jdbc) { super(jdbc,new ObjectMapper()); }
        @Override void completed(Transfer transfer) { if(fail) throw new IllegalStateException("Injected event failure");super.completed(transfer); }
    }
    static class FakeAccount implements AccountPostingClient {
        enum Mode { NORMAL, REJECT, LOST_AFTER_COMMIT, OUTCOME_UNAVAILABLE, AUTH_ONLY, BEFORE_AUTH }
        volatile Mode mode=Mode.NORMAL;volatile boolean unavailable;
        final Map<UUID,Outcome> outcomes=new HashMap<>();int postings,requests;
        @Override public synchronized Optional<Outcome> outcome(UUID id) { if(unavailable) throw new IllegalStateException("Simulated read timeout");return Optional.ofNullable(outcomes.get(id)); }
        @Override public synchronized void post(TransferWork w,String proof) {
            requests++;
            if(mode==Mode.BEFORE_AUTH) throw new IllegalStateException("Connection not established");
            var previous=outcomes.get(w.operationId());
            if(previous!=null && !previous.status().equals("AUTHORIZED")) return;
            if(previous==null && proof==null) throw new IllegalStateException("Customer proof missing");
            if(mode==Mode.AUTH_ONLY) { outcomes.put(w.operationId(),new Outcome(w.operationId(),w.id(),"AUTHORIZED",null,null,null,null));throw new IllegalStateException("Interrupted after authorization"); }
            if(mode==Mode.REJECT) { outcomes.put(w.operationId(),new Outcome(w.operationId(),w.id(),"REJECTED",409,"INSUFFICIENT_FUNDS","Insufficient funds",null));throw new IllegalStateException("Rejection response"); }
            postings++;var operation=new Operation(w.operationId(),w.id(),"TRANSFER","POSTED",Instant.now(),List.of(new Entry(w.sourceAccountId(),"DEBIT",w.amount(),w.currency()),new Entry(w.destinationAccountId(),"CREDIT",w.amount(),w.currency())));
            outcomes.put(w.operationId(),new Outcome(w.operationId(),w.id(),"POSTED",null,null,null,operation));
            if(mode==Mode.OUTCOME_UNAVAILABLE) { unavailable=true;throw new IllegalStateException("Commit acknowledged by database, response lost"); }
            if(mode==Mode.LOST_AFTER_COMMIT) throw new IllegalStateException("Response lost");
        }
        @Override public synchronized void expire(TransferWork w) {
            outcomes.putIfAbsent(w.operationId(),new Outcome(w.operationId(),w.id(),"REJECTED",409,"AUTHORIZATION_EXPIRED","Expired",null));
        }
        synchronized void reset() { mode=Mode.NORMAL;unavailable=false;postings=0;requests=0;outcomes.clear(); }
    }
    @Autowired TransferService service;@Autowired TransferProcessor processor;@Autowired TransferTransactions transactions;
    @Autowired FakeAccount account;@Autowired JdbcTemplate jdbc;@Autowired FailingOutbox outbox;
    Jwt customer() { return Jwt.withTokenValue("memory-only-test-token").header("alg","RS256").subject("alice").claim("realm_access",Map.of("roles",List.of("CUSTOMER"))).build(); }
    CreateTransferRequest body() { return new CreateTransferRequest(UUID.randomUUID(),UUID.randomUUID(),new BigDecimal("1.23"),"AZN"); }
    @BeforeEach void reset() { jdbc.update("delete from transfer_outbox");jdbc.update("delete from transfers");jdbc.update("delete from transfer_request_locks");account.reset();outbox.fail=false; }
    int events() { return jdbc.queryForObject("select count(*) from transfer_outbox",Integer.class); }
    @Test void completedReplayNeverPostsOrEmitsTwice() {
        var request=body();var a=service.create(request,"once",customer());var b=service.create(request,"once",customer());
        assertEquals(a.id(),b.id());assertEquals(TransferStatus.COMPLETED,b.status());assertEquals(1,account.postings);assertEquals(1,events());
        assertThrows(TransferProblem.class,() -> service.create(body(),"once",customer()));
    }
    @Test void numericallyEquivalentAmountsReplayTheEntireCompletedResponse() {
        var accounts=body();
        var request=new CreateTransferRequest(accounts.sourceAccountId(),accounts.destinationAccountId(),new BigDecimal("1.20"),accounts.currency());
        var original=service.create(request,"amount-scale",customer());
        var retry=new CreateTransferRequest(request.sourceAccountId(),request.destinationAccountId(),new BigDecimal("1.2"),request.currency());
        assertEquals(original,service.create(retry,"amount-scale",customer()));
        assertEquals(1,account.requests);assertEquals(1,account.postings);assertEquals(1,events());
    }
    @Test void identicalKeysAreIndependentForDifferentSubjects() {
        var request=body();
        var bob=Jwt.withTokenValue("bob-test-token").header("alg","RS256").subject("bob")
                .claim("realm_access",Map.of("roles",List.of("CUSTOMER"))).build();
        var aliceTransfer=service.create(request,"shared-key",customer());
        var bobTransfer=service.create(request,"shared-key",bob);
        assertNotEquals(aliceTransfer.id(),bobTransfer.id());
        assertNotEquals(aliceTransfer.operationId(),bobTransfer.operationId());
        assertEquals(2,account.postings);assertEquals(2,events());
    }
    @Test void concurrentDifferentPayloadsWithOneKeyAcceptOnlyOneTransfer() throws Exception {
        var first=body();var second=body();
        var start=new java.util.concurrent.CyclicBarrier(2);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var futures=new ArrayList<java.util.concurrent.Future<Object>>();
            for(var request:List.of(first,second)) futures.add(pool.submit(() -> {
                start.await();
                try { return service.create(request,"conflicting-race",customer()); }
                catch(TransferProblem conflict) { return conflict; }
            }));
            var results=new ArrayList<Object>();
            for(var future:futures) results.add(future.get(20,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter(TransferResponse.class::isInstance).count());
            assertEquals(1,results.stream().filter(TransferProblem.class::isInstance).count());
            var conflict=(TransferProblem)results.stream().filter(TransferProblem.class::isInstance).findFirst().orElseThrow();
            assertEquals(409,conflict.status());assertEquals("IDEMPOTENCY_CONFLICT",conflict.code());
            assertEquals(1,jdbc.queryForObject("select count(*) from transfers",Integer.class));
            assertEquals(1,account.postings);assertEquals(1,events());
        }
    }
    @Test void lostPostingResponseIsRecoveredFromConfirmedReceipt() {
        account.mode=FakeAccount.Mode.LOST_AFTER_COMMIT;var result=service.create(body(),"lost",customer());
        assertEquals(TransferStatus.COMPLETED,result.status());assertEquals(1,account.postings);assertEquals(1,events());
    }
    @Test void uncertainOutcomeSurvivesUntilTokenlessReconciliation() {
        account.mode=FakeAccount.Mode.OUTCOME_UNAVAILABLE;var pending=service.create(body(),"unknown",customer());
        assertEquals(TransferStatus.PENDING,pending.status());assertEquals(0,events());assertEquals(1,account.postings);
        account.unavailable=false;processor.advance(pending.id(),null);assertEquals(TransferStatus.COMPLETED,service.get(pending.id(),customer()).status());
        assertEquals(1,account.postings);assertEquals(1,events());
    }
    @Test void authorizedButUnpostedWorkCanResumeWithoutCustomerToken() {
        account.mode=FakeAccount.Mode.AUTH_ONLY;var pending=service.create(body(),"authorized",customer());assertEquals(TransferStatus.PENDING,pending.status());
        account.mode=FakeAccount.Mode.NORMAL;processor.advance(pending.id(),null);assertEquals(TransferStatus.COMPLETED,service.get(pending.id(),customer()).status());assertEquals(1,account.postings);
    }
    @Test void crashBeforeAuthorizationRequiresFreshProofUsingSameOperation() {
        account.mode=FakeAccount.Mode.BEFORE_AUTH;var request=body();var pending=service.create(request,"before-auth",customer());
        account.mode=FakeAccount.Mode.NORMAL;int calls=account.requests;processor.advance(pending.id(),null);assertEquals(calls,account.requests);assertEquals(0,account.postings);
        var complete=service.create(request,"before-auth",customer());assertEquals(pending.operationId(),complete.operationId());assertEquals(TransferStatus.COMPLETED,complete.status());
    }
    @Test void neverAuthorizedTransferFailsAfterItsDeadlineAndCannotPostLater() {
        account.mode=FakeAccount.Mode.BEFORE_AUTH;var request=body();var pending=service.create(request,"abandoned",customer());
        account.mode=FakeAccount.Mode.NORMAL;processor.advance(pending.id(),null);assertEquals(TransferStatus.PENDING,service.get(pending.id(),customer()).status());
        jdbc.update("update transfers set created_at=? where id=?",java.sql.Timestamp.from(Instant.now().minusSeconds(901)),pending.id());
        processor.advance(pending.id(),null);
        var expired=service.get(pending.id(),customer());assertEquals(TransferStatus.FAILED,expired.status());assertEquals("AUTHORIZATION_EXPIRED",expired.failureCode());
        assertEquals(TransferStatus.FAILED,service.create(request,"abandoned",customer()).status());assertEquals(0,account.postings);assertEquals(0,events());
    }
    @Test void rejectedReceiptIsTerminalEvenWhenFundsLaterBecomeAvailable() {
        account.mode=FakeAccount.Mode.REJECT;var request=body();var rejected=service.create(request,"reject",customer());assertEquals(TransferStatus.FAILED,rejected.status());
        account.mode=FakeAccount.Mode.NORMAL;assertEquals(TransferStatus.FAILED,service.create(request,"reject",customer()).status());assertEquals(0,account.postings);assertEquals(0,events());
    }
    @Test void failedCompletionEventRollsBackLocalCompletionAndRecovers() {
        outbox.fail=true;var pending=service.create(body(),"event-rollback",customer());assertEquals(TransferStatus.PENDING,pending.status());assertEquals(0,events());
        outbox.fail=false;processor.advance(pending.id(),null);assertEquals(TransferStatus.COMPLETED,service.get(pending.id(),customer()).status());assertEquals(1,account.postings);assertEquals(1,events());
    }
    @Test void concurrentIdenticalRequestsProduceOneTransferPostingAndEvent() throws Exception {
        var request=body();try(var pool=java.util.concurrent.Executors.newFixedThreadPool(6)) {
            var futures=new ArrayList<java.util.concurrent.Future<TransferResponse>>();for(int i=0;i<6;i++) futures.add(pool.submit(() -> service.create(request,"concurrent",customer())));
            var ids=new HashSet<UUID>();for(var future:futures) ids.add(future.get().id());assertEquals(1,ids.size());
            assertEquals(TransferStatus.COMPLETED,service.get(ids.iterator().next(),customer()).status());assertEquals(1,account.postings);assertEquals(1,events());
        }
    }
}
