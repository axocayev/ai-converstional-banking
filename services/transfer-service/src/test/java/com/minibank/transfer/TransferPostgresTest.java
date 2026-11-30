package com.minibank.transfer;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.Instant;
import com.sun.net.httpserver.HttpServer;
import com.minibank.account.AccountApplication;
import com.minibank.foundation.*;
import com.minibank.security.testing.JwtFixture;
import org.junit.jupiter.api.*;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;

/** Two real HTTP applications, two PostgreSQL databases, real account ledger; OAuth issuer is test-only. */
@Tag("postgres") @Testcontainers
class TransferPostgresTest {
    @Container static final PostgreSQLContainer ACCOUNT_DB=new PostgreSQLContainer("postgres:17.6-alpine").withDatabaseName("account_e2e").withUsername("account_test").withPassword(UUID.randomUUID().toString());
    @Container static final PostgreSQLContainer TRANSFER_DB=new PostgreSQLContainer("postgres:17.6-alpine").withDatabaseName("transfer_e2e").withUsername("transfer_test").withPassword(UUID.randomUUID().toString());
    static final Set<String> BLOCKED=ConcurrentHashMap.newKeySet();
    @TestConfiguration static class AccountIdentity {
        @Bean @Primary JwtDecoder testDecoder() { return JwtFixture.decoder("account-service"); }
        @Bean @Primary CustomerIdentityResolver testCustomers() { return identities(); }
    }
    @TestConfiguration static class TransferIdentity {
        @Bean @Primary JwtDecoder testDecoder() { return JwtFixture.decoder("transfer-service"); }
        @Bean @Primary CustomerIdentityResolver testCustomers() { return identities(); }
    }
    static CustomerIdentityResolver identities() { return subject -> {
        if(BLOCKED.contains(subject)) throw new ApiProblem(403,"CUSTOMER_BLOCKED","Customer is blocked");return JwtFixture.customerId(subject);
    }; }
    static ConfigurableApplicationContext accounts,transfers;
    static String accountUrl,transferUrl;
    static HttpServer tokenServer,proxy;
    static ExecutorService httpThreads;
    static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(3)).build();
    static final ObjectMapper JSON=new ObjectMapper();
    static final AtomicBoolean DROP_AFTER_COMMIT=new AtomicBoolean(),BLOCK_RECEIPTS=new AtomicBoolean();
    static JdbcTemplate accountJdbc,transferJdbc;
    static String serviceSecret;
    record Reply(int status,JsonNode body,String location) {}
    static Reply request(String base,String path,String method,Object body,String token,String key) throws Exception {
        var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(java.time.Duration.ofSeconds(40));
        if(token!=null) b.header("Authorization","Bearer "+token);
        if(key!=null) b.header("Idempotency-Key",key);
        b.header("Content-Type","application/json").method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        var r=HTTP.send(b.build(),HttpResponse.BodyHandlers.ofString());return new Reply(r.statusCode(),r.body().isBlank()?null:JSON.readTree(r.body()),r.headers().firstValue("Location").orElse(null));
    }
    @BeforeAll static void start() throws Exception {
        serviceSecret=UUID.randomUUID().toString();httpThreads=Executors.newCachedThreadPool();
        tokenServer=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);tokenServer.setExecutor(httpThreads);
        tokenServer.createContext("/token",exchange -> {
            String basic="Basic "+Base64.getEncoder().encodeToString(("transfer-service:"+serviceSecret).getBytes(StandardCharsets.UTF_8));
            if(!basic.equals(exchange.getRequestHeaders().getFirst("Authorization"))) { exchange.sendResponseHeaders(401,-1);exchange.close();return; }
            String form=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);String scope="";
            for(String field:form.split("&")) if(field.startsWith("scope=")) scope=URLDecoder.decode(field.substring(6),StandardCharsets.UTF_8);
            String jwt=JwtFixture.service("transfer-service","account-service",Set.copyOf(Arrays.asList(scope.split(" "))));
            byte[] bytes=JSON.writeValueAsBytes(Map.of("access_token",jwt,"token_type","Bearer","expires_in",300));
            exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });tokenServer.start();
        accounts=new SpringApplicationBuilder(AccountApplication.class,AccountIdentity.class).initializers(TransferPostgresTest::excludeTestComponents).run(args(ACCOUNT_DB,"account-service",false,null));
        accountUrl="http://127.0.0.1:"+accounts.getEnvironment().getRequiredProperty("local.server.port");
        accountJdbc=accounts.getBean(JdbcTemplate.class);
        proxy=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);proxy.setExecutor(httpThreads);
        proxy.createContext("/",exchange -> {
            try {
                String path=exchange.getRequestURI().toString();
                if(path.endsWith("/outcome") && BLOCK_RECEIPTS.get()) { exchange.sendResponseHeaders(503,-1);exchange.close();return; }
                var b=HttpRequest.newBuilder(URI.create(accountUrl+path)).timeout(java.time.Duration.ofSeconds(25));
                for(String header:List.of("Authorization","Idempotency-Key","X-Customer-Authorization","Content-Type","X-Correlation-ID")) {
                    String value=exchange.getRequestHeaders().getFirst(header);if(value!=null) b.header(header,value);
                }
                byte[] body=exchange.getRequestBody().readAllBytes();b.method(exchange.getRequestMethod(),body.length==0?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(body));
                var r=HTTP.send(b.build(),HttpResponse.BodyHandlers.ofByteArray());
                if(path.equals("/internal/v1/account-operations/transfers") && r.statusCode()==200 && DROP_AFTER_COMMIT.compareAndSet(true,false)) {
                    BLOCK_RECEIPTS.set(true);exchange.sendResponseHeaders(503,-1);exchange.close();return;
                }
                exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(r.statusCode(),r.body().length==0?-1:r.body().length);
                if(r.body().length>0) exchange.getResponseBody().write(r.body());exchange.close();
            } catch(Exception e) { try { exchange.sendResponseHeaders(503,-1); } finally { exchange.close(); } }
        });proxy.start();
        transfers=new SpringApplicationBuilder(TransferApplication.class,TransferIdentity.class).initializers(TransferPostgresTest::excludeTestComponents)
                .run(args(TRANSFER_DB,"transfer-service",true,"http://127.0.0.1:"+proxy.getAddress().getPort()));
        transferUrl="http://127.0.0.1:"+transfers.getEnvironment().getRequiredProperty("local.server.port");transferJdbc=transfers.getBean(JdbcTemplate.class);
    }
    static void excludeTestComponents(ConfigurableApplicationContext context) {
        // These contexts are launched programmatically, outside SpringBootTest's usual test-component filter.
        context.getBeanFactory().registerSingleton("e2eTestScanFilter",new org.springframework.boot.context.TypeExcludeFilter() {
            @Override public boolean match(org.springframework.core.type.classreading.MetadataReader reader,org.springframework.core.type.classreading.MetadataReaderFactory factory) {
                return reader.getClassMetadata().getClassName().contains("Test");
            }
        });
    }
    static String[] args(PostgreSQLContainer database,String name,boolean remote,String accountService) {
        var args=new ArrayList<>(List.of("--server.port=0","--spring.application.name="+name,"--DB_URL="+database.getJdbcUrl(),"--DB_USER="+database.getUsername(),"--DB_PASSWORD="+database.getPassword(),
                "--RABBITMQ_USER=test","--RABBITMQ_PASSWORD=test-only","--management.health.rabbit.enabled=false","--minibank.identity.remote="+remote,
                "--minibank.transfers.rabbit-enabled=false","--minibank.transfers.reconciliation-enabled=false"));
        String resources=System.getProperty(remote?"minibank.e2e.transfer-resources":"minibank.e2e.account-resources");
        if(resources==null) throw new IllegalStateException("Run through the postgresTest Gradle task to locate each application's own resources");
        args.add("--spring.config.location=file:"+resources+"/application.yml");
        args.add("--spring.liquibase.change-log=file:"+resources+"/db/changelog/db.changelog-master.yaml");
        if(remote) args.addAll(List.of("--INTERNAL_CLIENT_ID=transfer-service","--INTERNAL_CLIENT_SECRET="+serviceSecret,"--OAUTH_TOKEN_URI=http://127.0.0.1:"+tokenServer.getAddress().getPort()+"/token","--ACCOUNT_SERVICE_URL="+accountService));
        return args.toArray(String[]::new);
    }
    @AfterAll static void stop() {
        if(transfers!=null)transfers.close();if(accounts!=null)accounts.close();if(proxy!=null)proxy.stop(0);if(tokenServer!=null)tokenServer.stop(0);if(httpThreads!=null)httpThreads.shutdownNow();
    }
    @BeforeEach void clean() {
        DROP_AFTER_COMMIT.set(false);BLOCK_RECEIPTS.set(false);BLOCKED.clear();accountJdbc.execute("DROP TRIGGER IF EXISTS e2e_reject_credit ON ledger_entries");
        accountJdbc.execute("TRUNCATE deposit_liability_entries,deposit_liabilities,deposit_funding_intents,loan_disbursement_intents,transfer_posting_intents,ledger_entries,account_operations,accounts CASCADE");
        transferJdbc.execute("TRUNCATE transfer_outbox,transfers,transfer_request_locks CASCADE");
    }
    String user(String subject) { return JwtFixture.customer(subject); }
    String open(String subject,String funds) throws Exception {
        var account=request(accountUrl,"/api/v1/accounts","POST",Map.of("currency","AZN"),user(subject),null);assertEquals(201,account.status());String id=account.body().get("id").asText();
        if(new BigDecimal(funds).signum()>0) {
            UUID loan=UUID.randomUUID();var result=request(accountUrl,"/internal/v1/account-operations/loan-disbursements","POST",Map.of("operationId",UUID.randomUUID(),"loanId",loan,"accountId",id,"amount",funds,"currency","AZN","description","End-to-end test funds"),JwtFixture.service("loan-service","account-service",Set.of("internal:accounts:loans:disburse")),"e2e:"+loan);assertEquals(200,result.status());
        }
        return id;
    }
    Map<String,String> body(String a,String b,String amount) { return Map.of("sourceAccountId",a,"destinationAccountId",b,"amount",amount,"currency","AZN"); }
    BigDecimal balance(String id) { return accountJdbc.queryForObject("select balance from accounts where id=?",BigDecimal.class,UUID.fromString(id)); }
    @Test void differentCustomerRecipientAndDuplicatesUseOneAtomicLedgerPosting() throws Exception {
        String a=open("alice","100.00"),b=open("bob","0.00");var body=body(a,b,"10.00");
        var first=request(transferUrl,"/api/v1/transfers","POST",body,user("alice"),"once");assertEquals(201,first.status(),first.body().toString());assertEquals("COMPLETED",first.body().get("status").asText());
        var second=request(transferUrl,"/api/v1/transfers","POST",body,user("alice"),"once");assertEquals(first.body().get("id"),second.body().get("id"));
        assertEquals(new BigDecimal("90.00"),balance(a));assertEquals(new BigDecimal("10.00"),balance(b));
        assertEquals(2,accountJdbc.queryForObject("select count(*) from ledger_entries where operation_id=?",Integer.class,UUID.fromString(first.body().get("operationId").asText())));
        assertEquals(1,transferJdbc.queryForObject("select count(*) from transfer_outbox",Integer.class));
    }
    @Test void insufficientFundsAreTerminalAndNeverBecomeALaterDebit() throws Exception {
        String a=open("alice","1.00"),b=open("bob","0.00");var body=body(a,b,"2.00");
        var result=request(transferUrl,"/api/v1/transfers","POST",body,user("alice"),"insufficient");assertEquals(409,result.status());assertEquals("INSUFFICIENT_FUNDS",result.body().get("code").asText());
        assertEquals("FAILED",request(transferUrl,result.location(),"GET",null,user("alice"),null).body().get("status").asText());
        assertEquals(409,request(transferUrl,"/api/v1/transfers","POST",body,user("alice"),"insufficient").status());assertEquals(new BigDecimal("1.00"),balance(a));assertEquals(BigDecimal.ZERO.setScale(2),balance(b));
        assertEquals(0,transferJdbc.queryForObject("select count(*) from transfer_outbox",Integer.class));
    }
    @Test void lostResponseAfterCommitReconcilesWithoutCustomerTokenOrDoubleDebit() throws Exception {
        String a=open("alice","100.00"),b=open("bob","0.00");DROP_AFTER_COMMIT.set(true);
        var pending=request(transferUrl,"/api/v1/transfers","POST",body(a,b,"10.00"),user("alice"),"lost");assertEquals(202,pending.status());assertEquals("PENDING",pending.body().get("status").asText());
        assertEquals(new BigDecimal("90.00"),balance(a));assertEquals(0,transferJdbc.queryForObject("select count(*) from transfer_outbox",Integer.class));
        BLOCK_RECEIPTS.set(false);UUID id=UUID.fromString(pending.body().get("id").asText());transfers.getBean(TransferProcessor.class).advance(id,null);
        assertEquals("COMPLETED",request(transferUrl,"/api/v1/transfers/"+id,"GET",null,user("alice"),null).body().get("status").asText());
        assertEquals(new BigDecimal("90.00"),balance(a));assertEquals(new BigDecimal("10.00"),balance(b));assertEquals(1,transferJdbc.queryForObject("select count(*) from transfer_outbox",Integer.class));
    }
    @Test void authorizedRequestSurvivesPostingRollbackAndResumesWithoutToken() throws Exception {
        String a=open("alice","100.00"),b=open("bob","0.00");
        accountJdbc.execute("CREATE OR REPLACE FUNCTION mb_e2e_reject_credit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.direction='CREDIT' THEN RAISE EXCEPTION 'Injected write failure' USING ERRCODE='23514'; END IF; RETURN NEW; END $$");
        accountJdbc.execute("CREATE TRIGGER e2e_reject_credit BEFORE INSERT ON ledger_entries FOR EACH ROW EXECUTE FUNCTION mb_e2e_reject_credit()");
        var pending=request(transferUrl,"/api/v1/transfers","POST",body(a,b,"10.00"),user("alice"),"rollback");assertEquals(202,pending.status());assertEquals(new BigDecimal("100.00"),balance(a));
        accountJdbc.execute("DROP TRIGGER e2e_reject_credit ON ledger_entries");transfers.getBean(TransferProcessor.class).advance(UUID.fromString(pending.body().get("id").asText()),null);
        assertEquals(new BigDecimal("90.00"),balance(a));assertEquals(new BigDecimal("10.00"),balance(b));assertEquals(1,transferJdbc.queryForObject("select count(*) from transfer_outbox",Integer.class));
    }
    @Test void concurrentDuplicateAndCompetingTransfersCannotOverdraw() throws Exception {
        String a=open("alice","10.00"),b=open("bob","0.00");var body=body(a,b,"3.00");
        try(var pool=Executors.newFixedThreadPool(6)) {
            var tasks=new ArrayList<Future<Reply>>();for(int i=0;i<6;i++) tasks.add(pool.submit(() -> request(transferUrl,"/api/v1/transfers","POST",body,user("alice"),"same")));
            var ids=new HashSet<String>();for(var task:tasks) { var r=task.get(45,TimeUnit.SECONDS);assertTrue(r.status()==201 || r.status()==202);ids.add(r.body().get("id").asText()); }assertEquals(1,ids.size());
            tasks.clear();for(int i=0;i<5;i++) { String key="competing-"+i;tasks.add(pool.submit(() -> request(transferUrl,"/api/v1/transfers","POST",body,user("alice"),key))); }
            for(var task:tasks) { var r=task.get(45,TimeUnit.SECONDS);assertTrue(Set.of(201,202,409).contains(r.status())); }
        }
        assertEquals(new BigDecimal("1.00"),balance(a));assertEquals(new BigDecimal("9.00"),balance(b));
    }
    @Test void foreignSourceMissingScopeInactiveAndBlockedRecipientAreDenied() throws Exception {
        String a=open("alice","10.00"),b=open("bob","0.00");
        assertEquals(403,request(transferUrl,"/api/v1/transfers","POST",body(a,b,"1.00"),JwtFixture.operator(),"operator").status());
        assertEquals(404,request(transferUrl,"/api/v1/transfers","POST",body(a,b,"1.00"),user("bob"),"foreign").status());
        String noScope=JwtFixture.token("alice","CUSTOMER",Set.of("transfers:create"),Set.of(),"minibank-api","internet-banking",Instant.now().plusSeconds(300));
        assertEquals(403,request(transferUrl,"/api/v1/transfers","POST",body(a,b,"1.00"),noScope,"scope").status());
        accountJdbc.update("update accounts set status='BLOCKED' where id=?",UUID.fromString(b));
        assertEquals(409,request(transferUrl,"/api/v1/transfers","POST",body(a,b,"1.00"),user("alice"),"inactive").status());
        accountJdbc.update("update accounts set status='ACTIVE' where id=?",UUID.fromString(b));BLOCKED.add("bob");
        assertEquals(403,request(transferUrl,"/api/v1/transfers","POST",body(a,b,"1.00"),user("alice"),"blocked").status());assertEquals(new BigDecimal("10.00"),balance(a));
    }
}
