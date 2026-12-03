package com.minibank.ai.orchestrator.transfer;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.math.BigDecimal;
import java.time.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import com.zaxxer.hikari.*;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.tools.*;
import com.minibank.ai.orchestrator.graph.*;
import com.minibank.foundation.ApiProblem;
import static org.junit.jupiter.api.Assertions.*;

class PendingTransferWorkflowTest {
    static final UUID CUSTOMER=UUID.randomUUID(),SOURCE=UUID.randomUUID(),DESTINATION=UUID.randomUUID();
    HikariDataSource dataSource;JdbcTemplate jdbc;PendingTransferStore store;FakeBank bank;ConfirmedTransferService executor;
    GraphSessionStore sessions;TransferPreparationService preparation;UUID session;
    final TestClock clock=new TestClock();
    protected DataSource database(){
        var source=new HikariDataSource();source.setJdbcUrl("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");source.setUsername("sa");source.setPassword("");source.setMaximumPoolSize(10);return source;
    }
    @BeforeEach void setup() throws Exception {
        dataSource=(HikariDataSource)database();jdbc=new JdbcTemplate(dataSource);
        try(var connection=dataSource.getConnection()){
            var database=liquibase.database.DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new liquibase.database.jvm.JdbcConnection(connection));
            new liquibase.Liquibase("db/changelog/master.yaml",new liquibase.resource.ClassLoaderResourceAccessor(),database).update(new liquibase.Contexts(),new liquibase.LabelExpression());
        }
        store=new PendingTransferStore(jdbc,clock);bank=new FakeBank();executor=new ConfirmedTransferService(store,bank,new TransferAuthenticationPolicy(BigDecimal.ZERO,"",clock));
        sessions=new GraphSessionStore(jdbc);session=sessions.open(null,"alice",CUSTOMER).id();preparation=new TransferPreparationService(store,bank,new TransferAgent((i,m)->reading));
    }
    @AfterEach void cleanup(){dataSource.close();}
    static class TestClock extends Clock {
        Instant now=Instant.parse("2026-11-06T12:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return this;}public Instant instant(){return now;}
    }
    static Jwt user(String subject){return Jwt.withTokenValue("test-only-token").header("alg","RS256").subject(subject)
            .claim("realm_access",Map.of("roles",List.of("CUSTOMER"))).claim("resource_access",Map.of("minibank-api",Map.of("roles",List.of("transfers:create","accounts:read"))))
            .claim("scope","transfers:create accounts:read").build();}
    PendingTransfer pending(){return store.prepare(session,"alice",CUSTOMER,new TransferInput(SOURCE,DESTINATION,new BigDecimal("12.30"),"AZN"),"Lunch","**** 1234","**** 5678");}
    /** What the model reads in the next message. */
    String reading;String language="en";
    static String details(String source,String recipient,String amount,boolean fresh){
        return "{\"action\":\"PREPARE\",\"newTransfer\":"+fresh+",\"source\":"+quote(source)+",\"recipient\":"+quote(recipient)+",\"amount\":"+quote(amount)+",\"currency\":null,\"reference\":null}";
    }
    static String quote(String value){return value==null?"null":"\""+value+"\"";}
    static final String START=details(null,null,null,true),DECISION=START.replace("PREPARE","DECISION"),UNCLEAR=START.replace("PREPARE","UNCLEAR");
    GraphFactory graph(){
        Interpreter unused=(i,m)->{throw new AssertionError("No interpretation expected");};
        return new GraphFactory(new SupervisorAgent(new IntentRouter((IntentRouter.Classifier)m->"{\"intents\":[\"TRANSFER\"],\"language\":"+quote(language)+"}",1)),
                new AgentNode(List.of(new AccountAgent(unused),new TransferAgent(unused),new TransferHistoryAgent(),new LoanAgent(),new DepositAgent(),new KnowledgeAgent(),new MemoryAgent(),new ClarificationAgent(),new UnsupportedAgent()),1),new ToolRetrieverNode(new AccountAgent(unused),unused),new ResponseNode());
    }
    BankingAgentState conversation(String message,String meaning,TransferAgent.Context context){
        reading=meaning;
        var identity=new BankingAgentState.Identity(session,"alice",CUSTOMER);
        var graph=graph();
        return graph.run(identity,message,"Previous topics: [TRANSFER]","test-trace",null,AccountAgent.Context.empty(),context,preparation.bind(user("alice"),"test-trace"));
    }
    @Test void realGraphCollectsMissingFieldsPersistsDraftAndOnlyPrepares(){
        var start=conversation("Send money",START,TransferAgent.Context.empty());
        assertNull(start.transferAction());assertTrue(start.toolResults().getFirst().detail().contains("sender"));assertEquals(TransferAgent.Awaiting.SOURCE,start.transferContext().awaiting());assertFalse(start.toolResults().getFirst().detail().contains("recipient"));
        var source=conversation("from account-1",details("account-1",null,null,false),start.transferContext());
        var sessionBefore=sessions.open(session,"alice",CUSTOMER);sessions.save(sessionBefore,source);
        var restored=new GraphSessionStore(jdbc).open(session,"alice",CUSTOMER);
        assertEquals(source.transferContext(),restored.transferContext());
        String message="to "+DESTINATION+" 12.30 AZN reference \"Lunch\"",meaning=details(null,"ID1","12.30",false).replace("\"reference\":null","\"reference\":\"Lunch\"");
        var result=conversation(message,meaning,restored.transferContext());
        assertEquals("PREPARED",result.transferAction().status());assertEquals("**** 5678",result.transferAction().destination());assertEquals(0,bank.posts.get());
        assertEquals(result.transferAction().actionId(),conversation(message,meaning,result.transferContext()).transferAction().actionId());
    }
    BankingAgentState interactiveTurn(String message,String meaning){
        reading=meaning;
        var restarted=new GraphSessionStore(jdbc);var saved=restarted.open(session,"alice",CUSTOMER);
        var identity=new BankingAgentState.Identity(session,"alice",CUSTOMER);
        var graph=graph();
        var result=graph.run(identity,message,saved.summary(),"interactive-test",null,saved.accountContext(),saved.transferContext(),preparation.bind(user("alice"),"interactive-test"));
        restarted.save(saved,result);return result;
    }
    BankingAgentState sender(String value){return interactiveTurn(value,details(value.startsWith("account-")?value:"ID1",null,null,false));}
    BankingAgentState recipient(String value){return interactiveTurn(value,details(null,"ID1",null,false));}
    BankingAgentState amount(String value){return interactiveTurn(value,details(null,null,value,false));}
    @Test void interactiveConversationAsksOneQuestionAtATimeAndRestoresEveryStep(){
        var start=interactiveTurn("I want to transfer",START);
        assertEquals(TransferAgent.Awaiting.SOURCE,start.transferContext().awaiting());assertNull(start.transferAction());
        var sender=sender("account-1");
        assertEquals(SOURCE.toString(),sender.transferContext().source());assertEquals(TransferAgent.Awaiting.RECIPIENT,sender.transferContext().awaiting());assertTrue(sender.toolResults().getFirst().detail().contains("Which account"));assertNull(sender.transferAction());
        var recipient=recipient(DESTINATION.toString());
        assertEquals(TransferAgent.Awaiting.AMOUNT,recipient.transferContext().awaiting());assertEquals(DESTINATION.toString(),recipient.transferContext().recipient());
        assertTrue(recipient.toolResults().getFirst().detail().contains("How much"));assertNull(recipient.transferAction());
        var preview=amount("77");
        assertEquals(TransferAgent.Awaiting.REVIEW,preview.transferContext().awaiting());assertEquals("77.00",preview.transferAction().amount());assertEquals("PREPARED",preview.transferAction().status());
        assertNotNull(preview.transferAction().actionId());assertEquals(1,store.list(session,"alice",CUSTOMER).size());
        assertNull(interactiveTurn("yes",DECISION).transferAction());assertEquals(0,bank.posts.get());assertEquals(0,bank.movements.get());
    }
    @Test void invalidInteractiveAnswersKeepValidFieldsAndNeverAdvanceWithoutValidation(){
        interactiveTurn("I want to transfer",START);
        var foreign=sender(DESTINATION.toString());assertEquals(TransferAgent.Awaiting.SOURCE,foreign.transferContext().awaiting());assertNull(foreign.transferAction());
        sender("account-1");
        var missing=recipient(UUID.randomUUID().toString());
        assertEquals(TransferAgent.Awaiting.RECIPIENT,missing.transferContext().awaiting());assertEquals(SOURCE.toString(),missing.transferContext().source());assertTrue(missing.transferContext().recipient().isEmpty());
        recipient(DESTINATION.toString());
        for(String value:List.of("-1","0","1.234","77,5","2000")){
            var invalid=amount(value);assertNull(invalid.transferAction());assertEquals(TransferAgent.Awaiting.AMOUNT,invalid.transferContext().awaiting());
            assertEquals(SOURCE.toString(),invalid.transferContext().source());assertEquals(DESTINATION.toString(),invalid.transferContext().recipient());
        }
        assertEquals("12.50",amount("12.50").transferAction().amount());assertEquals(0,bank.posts.get());
    }
    @Test void azerbaijaniInteractiveConversationKeepsLanguageAcrossBareReplies(){
        language="az";assertEquals(TransferAgent.Awaiting.SOURCE,interactiveTurn("Pul köçürmək istəyirəm",START).transferContext().awaiting());
        language=null;var recipientQuestion=sender("account-1");assertEquals("az",recipientQuestion.transferContext().language());assertTrue(recipientQuestion.toolResults().getFirst().detail().contains("Hansı hesaba"));
        assertTrue(recipient(DESTINATION.toString()).toolResults().getFirst().detail().contains("Nə qədər"));
        var preview=amount("77");assertEquals("77.00",preview.transferAction().amount());assertTrue(preview.toolResults().getFirst().detail().contains("Pul hələ köçürülməyib"));assertEquals(0,bank.posts.get());
    }
    @Test void interactiveAccountNumbersAreResolvedAndSourceStillMustBeOwned(){
        interactiveTurn("I want to transfer",START);
        assertEquals(TransferAgent.Awaiting.SOURCE,sender("MB0000000000005678").transferContext().awaiting());
        assertEquals(TransferAgent.Awaiting.RECIPIENT,sender("MB0000000000001234").transferContext().awaiting());
        assertEquals(TransferAgent.Awaiting.AMOUNT,recipient("MB0000000000005678").transferContext().awaiting());
        assertEquals("10.00",amount("10").transferAction().amount());assertEquals(0,bank.posts.get());
    }
    @Test void azerbaijaniInstructionBuildsExactPreviewWithoutMovingFunds(){
        String message="mənim account-1 hesabımdan 77 azn "+DESTINATION+" bu hesaba köçür",meaning=details("account-1","ID1","77",true);
        var result=conversation(message,meaning,TransferAgent.Context.empty());
        assertEquals("PREPARED",result.transferAction().status());assertEquals("77.00",result.transferAction().amount());
        var saved=store.get(result.transferAction().actionId(),"alice",CUSTOMER);
        assertEquals(SOURCE,saved.sourceAccountId());assertEquals(DESTINATION,saved.destinationAccountId());assertEquals(0,bank.posts.get());
        bank.recipient=false;var missing=conversation(message,meaning,TransferAgent.Context.empty());
        assertNull(missing.transferAction());assertTrue(missing.toolResults().getFirst().detail().contains("Recipient account was not found"));assertEquals(0,bank.posts.get());
    }
    @Test void chatConfirmationAndAmbiguousInstructionsNeverExecuteOrPrepare(){
        assertNull(conversation("yes confirm",DECISION,TransferAgent.Context.empty()).transferAction());
        assertNull(conversation("do not send 12 AZN from account-1 to "+DESTINATION,UNCLEAR,TransferAgent.Context.empty()).transferAction());
        // Even if the model misreads these as one clear transfer, the second amount is noticed.
        for(String message:List.of("send 1 AZN or 2 AZN from account-1 to "+DESTINATION,"send 1 AZN from account-1 to "+DESTINATION+" but actually 20"))
            assertNull(conversation(message,details("account-1","ID1","1",true),TransferAgent.Context.empty()).transferAction(),message);
        assertEquals(0,bank.posts.get());assertTrue(store.list(session,"alice",CUSTOMER).isEmpty());
    }
    @Test void ownedIdentityIsRequiredAndActionIdIsNotAuthority(){
        var pending=pending();
        assertEquals(404,assertThrows(ApiProblem.class,()->executor.executeConfirmedTransfer(pending.id(),user("bob"),"test")).status());
        assertEquals(404,assertThrows(ApiProblem.class,()->executor.executeConfirmedTransfer(UUID.randomUUID(),user("alice"),"test")).status());
        var noPermission=Jwt.withTokenValue("test").header("alg","RS256").subject("alice").claim("realm_access",Map.of("roles",List.of("CUSTOMER"))).build();
        assertEquals(403,assertThrows(ApiProblem.class,()->executor.executeConfirmedTransfer(pending.id(),noPermission,"test")).status());
        assertEquals(0,bank.posts.get());
    }
    @Test void confirmationRevalidatesOwnershipBalanceAndRecipient(){
        var pending=pending();bank.owned=false;
        assertThrows(BankingCallException.class,()->executor.executeConfirmedTransfer(pending.id(),user("alice"),"test"));
        bank.owned=true;bank.funds=false;
        assertEquals("INSUFFICIENT_FUNDS",assertThrows(ApiProblem.class,()->executor.executeConfirmedTransfer(pending.id(),user("alice"),"test")).code());
        bank.funds=true;bank.recipient=false;
        assertEquals("RECIPIENT_NOT_FOUND",assertThrows(ApiProblem.class,()->executor.executeConfirmedTransfer(pending.id(),user("alice"),"test")).code());
        assertEquals("PREPARED",store.get(pending.id(),"alice",CUSTOMER).status());assertEquals(0,bank.posts.get());
    }
    @Test void duplicateClicksAndConcurrentConfirmationPostOnlyOnce() throws Exception {
        var pending=pending();var barrier=new CyclicBarrier(8);
        try(var pool=Executors.newFixedThreadPool(8)){
            List<Future<com.minibank.ai.TransferAction>> futures=new ArrayList<>();
            for(int i=0;i<8;i++)futures.add(pool.submit(()->{barrier.await();return executor.executeConfirmedTransfer(pending.id(),user("alice"),"race");}));
            for(var future:futures)assertEquals(pending.id(),future.get(20,TimeUnit.SECONDS).actionId());
        }
        var completed=executor.executeConfirmedTransfer(pending.id(),user("alice"),"replay");
        assertEquals("COMPLETED",completed.status());assertNotNull(completed.transferId());assertNotNull(completed.operationId());
        assertEquals(1,bank.posts.get());assertEquals(1,bank.movements.get());
    }
    @Test void cancellationRacingConfirmationHasOnlyOneAuthoritativeOutcome() throws Exception {
        var pending=pending();var barrier=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)){
            var confirmation=pool.submit(()->{barrier.await();return executor.executeConfirmedTransfer(pending.id(),user("alice"),"confirm-race");});
            var cancellation=pool.submit(()->{barrier.await();try{return executor.cancel(pending.id(),user("alice"),"cancel-race").status();}catch(ApiProblem conflict){assertEquals(409,conflict.status());return "ALREADY_CONFIRMED";}});
            confirmation.get(20,TimeUnit.SECONDS);String cancelled=cancellation.get(20,TimeUnit.SECONDS);
            var result=executor.get(pending.id(),user("alice"),"final");
            if(cancelled.equals("CANCELLED")){assertEquals("CANCELLED",result.status());assertEquals(0,bank.movements.get());}
            else {assertEquals("COMPLETED",result.status());assertEquals(1,bank.movements.get());}
        }
    }
    @Test void lostResponseIsRecoveredFromAuthoritativeReceipt(){
        var pending=pending();bank.loseResponse=true;
        var result=executor.executeConfirmedTransfer(pending.id(),user("alice"),"lost");
        assertEquals("COMPLETED",result.status());assertEquals(bank.receipts.values().iterator().next().id(),result.transferId());assertEquals(1,bank.movements.get());
    }
    @Test void unknownOutcomeNeverBecomesInventedFailureAndReconcilesByOperationId(){
        var pending=pending();bank.readUnavailable=true;bank.loseResponse=true;
        var result=executor.executeConfirmedTransfer(pending.id(),user("alice"),"unknown");assertEquals("UNKNOWN",result.status());assertNull(result.transferId());
        bank.readUnavailable=false;var recovered=new ConfirmedTransferService(new PendingTransferStore(jdbc,clock),bank,new TransferAuthenticationPolicy(BigDecimal.ZERO,"",clock));
        var receipt=recovered.get(pending.id(),user("alice"),"recover");assertEquals("COMPLETED",receipt.status());assertEquals(1,bank.movements.get());
        // A known pending operation is subsequently read by its stable operation ID.
        var second=store.prepare(session,"alice",CUSTOMER,new TransferInput(SOURCE,DESTINATION,new BigDecimal("3.00"),"AZN"),"Next","****","****");
        bank.loseResponse=false;bank.resultStatus="PENDING";
        var processing=recovered.executeConfirmedTransfer(second.id(),user("alice"),"pending");assertEquals("PROCESSING",processing.status());assertNotNull(processing.operationId());
        recovered.get(second.id(),user("alice"),"poll");assertEquals(processing.operationId(),bank.lastOperationRead);
    }
    @Test void unknownRetriesReuseSameKeyEvenWhenReceiptReadsRemainUnavailable(){
        var pending=pending();bank.loseResponse=true;bank.readUnavailable=true;
        assertEquals("UNKNOWN",executor.executeConfirmedTransfer(pending.id(),user("alice"),"first").status());
        assertEquals("UNKNOWN",executor.executeConfirmedTransfer(pending.id(),user("alice"),"second").status());
        assertEquals(2,bank.posts.get());assertEquals(1,bank.movements.get());assertEquals(Set.of(pending.idempotencyKey()),bank.receipts.keySet());
    }
    @Test void receiptWithAnotherPayloadCannotFinalizeAnAction(){
        var pending=pending();store.claim(pending).orElseThrow();
        var forged=new TransferReceipt(UUID.randomUUID(),UUID.randomUUID(),SOURCE,DESTINATION,BigDecimal.ONE,"AZN","COMPLETED","MBT-forged",null,CUSTOMER,pending.idempotencyKey());
        assertThrows(IllegalStateException.class,()->store.record(pending,forged));
        assertEquals("PROCESSING",store.get(pending.id(),"alice",CUSTOMER).status());
    }
    @Test void editedPreviewInvalidatesOldUnconfirmedAction(){
        var original=pending();var edited=store.prepare(session,"alice",CUSTOMER,new TransferInput(SOURCE,DESTINATION,new BigDecimal("2.00"),"AZN"),"Changed","****","****");
        assertEquals("PREPARED",edited.status());assertEquals("CANCELLED",executor.executeConfirmedTransfer(original.id(),user("alice"),"stale-preview").status());assertEquals(0,bank.posts.get());
    }
    @Test void interruptedClaimResumesAfterLeaseWithSameKeyAndImmutableInput(){
        var pending=pending();assertTrue(store.claim(pending).isPresent());
        executor.executeConfirmedTransfer(pending.id(),user("alice"),"duplicate");assertEquals(0,bank.posts.get());
        clock.now=clock.now.plusSeconds(61);
        var result=executor.executeConfirmedTransfer(pending.id(),user("alice"),"resume");
        assertEquals("COMPLETED",result.status());assertEquals(Set.of(pending.idempotencyKey()),bank.receipts.keySet());assertEquals(1,bank.movements.get());
    }
    @Test void cancellationExpirationAndTerminalFailureNeverMoveFunds(){
        var pending=pending();assertEquals("CANCELLED",executor.cancel(pending.id(),user("alice"),"cancel").status());
        assertEquals("CANCELLED",executor.executeConfirmedTransfer(pending.id(),user("alice"),"replay").status());
        UUID other=sessions.open(null,"alice",CUSTOMER).id();var expiring=store.prepare(other,"alice",CUSTOMER,pending.input(),"","****","****");
        clock.now=clock.now.plusSeconds(301);assertEquals("EXPIRED",executor.executeConfirmedTransfer(expiring.id(),user("alice"),"expired").status());assertEquals(0,bank.movements.get());
        var failed=store.prepare(other,"alice",CUSTOMER,new TransferInput(SOURCE,DESTINATION,new BigDecimal("2.00"),"AZN"),"","****","****");
        bank.resultStatus="FAILED";assertEquals("FAILED",executor.executeConfirmedTransfer(failed.id(),user("alice"),"reject").status());
        bank.resultStatus="COMPLETED";assertEquals("FAILED",executor.executeConfirmedTransfer(failed.id(),user("alice"),"retry").status());assertEquals(0,bank.movements.get());
    }
    @Test void cancelledOrExpiredTransferCanBePreparedAgainButCompletedCannot(){
        var first=pending();executor.cancel(first.id(),user("alice"),"cancel");
        var second=pending();assertNotEquals(first.id(),second.id());assertEquals("PREPARED",second.status());assertEquals(second.id(),pending().id());
        clock.now=clock.now.plusSeconds(301);
        var third=pending();assertNotEquals(second.id(),third.id());assertEquals("PREPARED",third.status());
        assertEquals("COMPLETED",executor.executeConfirmedTransfer(third.id(),user("alice"),"confirm").status());
        assertEquals(third.id(),pending().id());assertEquals(1,bank.movements.get());
    }
    @Test void bankStepUpPolicyCannotBeSatisfiedByChatOrClientFlags(){
        var pending=pending();var secured=new ConfirmedTransferService(store,bank,new TransferAuthenticationPolicy(new BigDecimal("10"),"bank-mfa",clock));
        assertEquals("ADDITIONAL_AUTHENTICATION_REQUIRED",assertThrows(ApiProblem.class,()->secured.executeConfirmedTransfer(pending.id(),user("alice"),"step-up")).code());
        assertEquals("PREPARED",store.get(pending.id(),"alice",CUSTOMER).status());assertEquals(0,bank.posts.get());
        Jwt base=user("alice");var mfa=Jwt.withTokenValue("mfa").headers(h->h.putAll(base.getHeaders())).claims(c->c.putAll(base.getClaims())).claim("acr","bank-mfa").claim("auth_time",clock.instant().getEpochSecond()).build();
        assertEquals("COMPLETED",secured.executeConfirmedTransfer(pending.id(),mfa,"mfa").status());
    }
    @Test void concurrentPreparationReusesOneOpaqueAction() throws Exception {
        try(var pool=Executors.newFixedThreadPool(4)){
            List<Future<PendingTransfer>> futures=new ArrayList<>();for(int i=0;i<4;i++)futures.add(pool.submit(this::pending));
            Set<UUID> ids=new HashSet<>();for(var future:futures)ids.add(future.get(20,TimeUnit.SECONDS).id());assertEquals(1,ids.size());
        }
        assertEquals(0,bank.posts.get());
    }
    @Test void postgresRejectsChangesToPreparedPayload() throws Exception {
        try(var connection=dataSource.getConnection()){Assumptions.assumeTrue(connection.getMetaData().getDatabaseProductName().equals("PostgreSQL"));}
        var pending=pending();assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("update ai_pending_transfers set amount=1 where id=?",pending.id()));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("update ai_pending_transfers set expires_at=CURRENT_TIMESTAMP where id=?",pending.id()));
    }
    static class FakeBank implements BankingApiClient {
        final AtomicInteger posts=new AtomicInteger(),movements=new AtomicInteger();final Map<String,TransferReceipt> receipts=new ConcurrentHashMap<>();
        volatile boolean owned=true,funds=true,recipient=true,loseResponse=false,readUnavailable=false;volatile String resultStatus="COMPLETED";volatile UUID lastOperationRead;
        public Identity identity(Jwt user,String trace){return new Identity(user.getSubject(),CUSTOMER);}
        public List<Balance> balances(CustomerContext c){return List.of(account(c,SOURCE));}
        public Balance account(CustomerContext c,UUID id){if(!owned||!SOURCE.equals(id))throw new BankingCallException(Status.DENIED,"NOT_OWNED");return new Balance(SOURCE,"AZN",funds?new BigDecimal("1000.00"):BigDecimal.ZERO,"ACTIVE","**** 1234");}
        public Recipient resolveRecipient(CustomerContext c,String identifier){
            if(recipient&&(SOURCE.toString().equals(identifier)||"MB0000000000001234".equals(identifier)))return new Recipient(SOURCE,"**** 1234","AZN");
            if(!recipient||!DESTINATION.toString().equals(identifier)&&!"MB0000000000005678".equals(identifier))throw new BankingCallException(Status.NOT_FOUND,"RECIPIENT_NOT_FOUND");
            return new Recipient(DESTINATION,"**** 5678","AZN");
        }
        public TransferPreview preview(CustomerContext c,TransferInput input){return new TransferPreview(input.sourceAccountId(),input.destinationAccountId(),input.amount(),"AZN",funds,"ADVISORY_ONLY");}
        public synchronized TransferReceipt executeTransfer(CustomerContext c,TransferInput input,String key){
            posts.incrementAndGet();var receipt=receipts.computeIfAbsent(key,k->{if(resultStatus.equals("COMPLETED"))movements.incrementAndGet();return new TransferReceipt(UUID.randomUUID(),UUID.randomUUID(),input.sourceAccountId(),input.destinationAccountId(),input.amount(),input.currency(),resultStatus,"MBT-test",resultStatus.equals("FAILED")?"INSUFFICIENT_FUNDS":null,CUSTOMER,key);});
            if(loseResponse)throw new BankingCallException(Status.UNCERTAIN,"LOST_RESPONSE");return receipt;
        }
        public Optional<TransferReceipt> findTransfer(CustomerContext c,String key,UUID operationId){lastOperationRead=operationId;if(readUnavailable)throw new BankingCallException(Status.UNAVAILABLE,"UNAVAILABLE");return Optional.ofNullable(receipts.get(key));}
        public Transactions transactions(CustomerContext c,UUID id,int page,int size){throw new UnsupportedOperationException();}
        public Loans loans(CustomerContext c,int page,int size){throw new UnsupportedOperationException();}
        public List<Deposit> deposits(CustomerContext c,int page,int size){throw new UnsupportedOperationException();}
        public Operation transfer(CustomerContext c,TransferInput input,String key){throw new AssertionError("Generic mutation must never execute");}
        public Operation applyLoan(CustomerContext c,LoanInput input,String key){throw new AssertionError();}
        public Operation openDeposit(CustomerContext c,DepositInput input,String key){throw new AssertionError();}
    }
}
