package com.minibank.loan;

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
class LoanPostgresTest {
    @Container static final PostgreSQLContainer ACCOUNT_DB=new PostgreSQLContainer("postgres:17.6-alpine").withDatabaseName("account_e2e").withUsername("account_test").withPassword(UUID.randomUUID().toString());
    @Container static final PostgreSQLContainer LOAN_DB=new PostgreSQLContainer("postgres:17.6-alpine").withDatabaseName("loan_e2e").withUsername("loan_test").withPassword(UUID.randomUUID().toString());
    static final Set<String> BLOCKED=ConcurrentHashMap.newKeySet();
    @TestConfiguration static class AccountIdentity {
        @Bean @Primary JwtDecoder testDecoder() { return JwtFixture.decoder("account-service"); }
        @Bean @Primary CustomerIdentityResolver testCustomers() { return identities(); }
    }
    @TestConfiguration static class LoanIdentity {
        @Bean @Primary JwtDecoder testDecoder() { return JwtFixture.decoder("loan-service"); }
        @Bean @Primary CustomerIdentityResolver testCustomers() { return identities(); }
        @Bean @Primary CustomerEligibilityClient testEligibility() { return id -> {
            if(BLOCKED.stream().map(JwtFixture::customerId).anyMatch(id::equals)) throw new ApiProblem(403,"CUSTOMER_BLOCKED","Customer is blocked");
        }; }
    }
    static CustomerIdentityResolver identities() { return subject -> {
        if(BLOCKED.contains(subject)) throw new ApiProblem(403,"CUSTOMER_BLOCKED","Customer is blocked");return JwtFixture.customerId(subject);
    }; }
    static ConfigurableApplicationContext accounts,loans;
    static String accountUrl,loanUrl;
    static HttpServer tokenServer,proxy;
    static ExecutorService httpThreads;
    static final HttpClient HTTP=HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(3)).build();
    static final ObjectMapper JSON=new ObjectMapper();
    static final AtomicBoolean DROP_AFTER_COMMIT=new AtomicBoolean(),BLOCK_RECEIPTS=new AtomicBoolean();
    static JdbcTemplate accountJdbc,loanJdbc;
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
            String basic="Basic "+Base64.getEncoder().encodeToString(("loan-service:"+serviceSecret).getBytes(StandardCharsets.UTF_8));
            if(!basic.equals(exchange.getRequestHeaders().getFirst("Authorization"))) { exchange.sendResponseHeaders(401,-1);exchange.close();return; }
            String form=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);String scope="";
            for(String field:form.split("&")) if(field.startsWith("scope=")) scope=URLDecoder.decode(field.substring(6),StandardCharsets.UTF_8);
            String jwt=JwtFixture.service("loan-service","account-service",Set.copyOf(Arrays.asList(scope.split(" "))));
            byte[] bytes=JSON.writeValueAsBytes(Map.of("access_token",jwt,"token_type","Bearer","expires_in",300));
            exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
        });tokenServer.start();
        accounts=new SpringApplicationBuilder(AccountApplication.class,AccountIdentity.class).initializers(LoanPostgresTest::excludeTestComponents).run(args(ACCOUNT_DB,"account-service",false,null));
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
                if(path.equals("/internal/v1/account-operations/loan-disbursements") && r.statusCode()==200 && DROP_AFTER_COMMIT.compareAndSet(true,false)) {
                    BLOCK_RECEIPTS.set(true);exchange.sendResponseHeaders(503,-1);exchange.close();return;
                }
                exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(r.statusCode(),r.body().length==0?-1:r.body().length);
                if(r.body().length>0) exchange.getResponseBody().write(r.body());exchange.close();
            } catch(Exception e) { try { exchange.sendResponseHeaders(503,-1); } finally { exchange.close(); } }
        });proxy.start();
        loans=new SpringApplicationBuilder(LoanServiceApplication.class,LoanIdentity.class).initializers(LoanPostgresTest::excludeTestComponents)
                .run(args(LOAN_DB,"loan-service",true,"http://127.0.0.1:"+proxy.getAddress().getPort()));
        loanUrl="http://127.0.0.1:"+loans.getEnvironment().getRequiredProperty("local.server.port");loanJdbc=loans.getBean(JdbcTemplate.class);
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
                "--minibank.loans.reconciliation-enabled=false"));
        String resources=System.getProperty(remote?"minibank.e2e.loan-resources":"minibank.e2e.account-resources");
        if(resources==null) throw new IllegalStateException("Run through the postgresTest Gradle task to locate each application's own resources");
        args.add("--spring.config.location=file:"+resources+"/application.yml");
        args.add("--spring.liquibase.change-log=file:"+resources+"/db/changelog/db.changelog-master.yaml");
        if(remote) args.addAll(List.of("--INTERNAL_CLIENT_ID=loan-service","--INTERNAL_CLIENT_SECRET="+serviceSecret,"--OAUTH_TOKEN_URI=http://127.0.0.1:"+tokenServer.getAddress().getPort()+"/token","--ACCOUNT_SERVICE_URL="+accountService));
        return args.toArray(String[]::new);
    }
    @AfterAll static void stop() {
        if(loans!=null)loans.close();if(accounts!=null)accounts.close();if(proxy!=null)proxy.stop(0);if(tokenServer!=null)tokenServer.stop(0);if(httpThreads!=null)httpThreads.shutdownNow();
    }
    @BeforeEach void clean() {
        DROP_AFTER_COMMIT.set(false);BLOCK_RECEIPTS.set(false);BLOCKED.clear();accountJdbc.execute("DROP TRIGGER IF EXISTS e2e_reject_credit ON ledger_entries");
        accountJdbc.execute("TRUNCATE deposit_liability_entries,deposit_liabilities,deposit_funding_intents,loan_disbursement_intents,transfer_posting_intents,ledger_entries,account_operations,accounts CASCADE");
        loanJdbc.execute("TRUNCATE loan_decision_audit,loans,loan_applications,loan_submission_locks CASCADE");
        loanJdbc.update("update loan_products set annual_interest_rate=12,active=true where id=?",UUID.fromString("70000000-0000-4000-8000-000000000001"));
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
    String operator() { return JwtFixture.token("operator","BANK_OPERATOR",Set.of("loans:approve","customers:read"),Set.of("loans:approve","customers:read"),"minibank-api","internet-banking",Instant.now().plusSeconds(300),JwtFixture.customerId("alice")); }
    String admin() { return JwtFixture.token("admin","ADMIN",Set.of("loans:approve","customers:read"),Set.of("loans:approve","customers:read"),"minibank-api","internet-banking",Instant.now().plusSeconds(300)); }
    Map<String,Object> applicationBody(String account) { return Map.of("productId","70000000-0000-4000-8000-000000000001","disbursementAccountId",account,"amount","1000.00","termMonths",12); }
    JsonNode submit(String account,String key) throws Exception {
        var r=request(loanUrl,"/api/v1/loans/applications","POST",applicationBody(account),user("alice"),key);assertEquals(201,r.status(),String.valueOf(r.body()));return r.body();
    }
    Reply approve(JsonNode app,String token) throws Exception { return request(loanUrl,"/api/v1/loans/applications/"+app.get("id").asText()+"/approve","POST",Map.of(),token,null); }
    @Test void approvalCreditsOnceAndCreatesOneLoanWithBalance() throws Exception {
        String account=open("alice","0.00");var app=submit(account,"once");
        var first=approve(app,operator());assertEquals(200,first.status(),String.valueOf(first.body()));assertEquals("DISBURSED",first.body().get("status").asText());
        assertEquals(200,approve(app,admin()).status());assertEquals(new BigDecimal("1000.00"),balance(account));
        var page=request(loanUrl,"/api/v1/loans","GET",null,user("alice"),null);assertEquals("1000.00",page.body().get("items").get(0).get("remainingPrincipal").asText());
        assertEquals(1,loanJdbc.queryForObject("select count(*) from loans",Integer.class));
        assertEquals(1,accountJdbc.queryForObject("select count(*) from ledger_entries where operation_id=?",Integer.class,UUID.fromString(app.get("operationId").asText())));
    }
    @Test void roleScopeOwnershipAndAccountStatusAreRequired() throws Exception {
        String account=open("alice","0.00");var app=submit(account,"roles");assertEquals(403,approve(app,user("alice")).status());
        String review=JwtFixture.token("operator","BANK_OPERATOR",Set.of("applications:review"),Set.of("applications:review"),"minibank-api","internet-banking",Instant.now().plusSeconds(300));
        assertEquals(403,approve(app,review).status());assertEquals(404,request(loanUrl,"/api/v1/loans/applications","POST",applicationBody(account),user("bob"),"foreign").status());
        accountJdbc.update("update accounts set status='BLOCKED' where id=?",UUID.fromString(account));
        assertEquals(409,approve(app,operator()).status());accountJdbc.update("update accounts set status='ACTIVE' where id=?",UUID.fromString(account));
        BLOCKED.add("alice");assertEquals(403,approve(app,operator()).status());BLOCKED.clear();assertEquals(200,approve(app,admin()).status());
    }
    @Test void lostResponseAfterCreditKeepsApprovalPendingUntilReconciled() throws Exception {
        String account=open("alice","0.00");var app=submit(account,"unknown");DROP_AFTER_COMMIT.set(true);
        var result=approve(app,operator());assertEquals(202,result.status());assertEquals("APPROVED",result.body().get("status").asText());assertEquals(new BigDecimal("1000.00"),balance(account));assertEquals(0,loanJdbc.queryForObject("select count(*) from loans",Integer.class));
        BLOCK_RECEIPTS.set(false);loans.getBean(LoanDisbursementProcessor.class).advance(UUID.fromString(app.get("id").asText()));
        assertEquals(1,loanJdbc.queryForObject("select count(*) from loans",Integer.class));assertEquals(new BigDecimal("1000.00"),balance(account));
    }
    @Test void postingRollbackLeavesAuthorizedWorkAndNoPartialLoan() throws Exception {
        String account=open("alice","0.00");var app=submit(account,"rollback");
        accountJdbc.execute("CREATE OR REPLACE FUNCTION mb_e2e_reject_credit() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.direction='CREDIT' THEN RAISE EXCEPTION 'Injected write failure' USING ERRCODE='23514'; END IF; RETURN NEW; END $$");
        accountJdbc.execute("CREATE TRIGGER e2e_reject_credit BEFORE INSERT ON ledger_entries FOR EACH ROW EXECUTE FUNCTION mb_e2e_reject_credit()");
        assertEquals(202,approve(app,operator()).status());assertEquals(new BigDecimal("0.00"),balance(account));assertEquals(0,loanJdbc.queryForObject("select count(*) from loans",Integer.class));
        accountJdbc.execute("DROP TRIGGER e2e_reject_credit ON ledger_entries");loans.getBean(LoanDisbursementProcessor.class).advance(UUID.fromString(app.get("id").asText()));
        assertEquals(new BigDecimal("1000.00"),balance(account));assertEquals(1,loanJdbc.queryForObject("select count(*) from loans",Integer.class));
    }
    @Test void concurrentDecisionsCannotDuplicateCredit() throws Exception {
        String account=open("alice","0.00");var app=submit(account,"concurrent");try(var pool=Executors.newFixedThreadPool(6)) {
            var tasks=new ArrayList<Future<Reply>>();for(int i=0;i<6;i++)tasks.add(pool.submit(() -> approve(app,operator())));
            for(var task:tasks)assertTrue(Set.of(200,202).contains(task.get(45,TimeUnit.SECONDS).status()));
        }
        assertEquals(new BigDecimal("1000.00"),balance(account));assertEquals(1,loanJdbc.queryForObject("select count(*) from loans",Integer.class));assertEquals(1,loanJdbc.queryForObject("select count(*) from loan_decision_audit where action='APPROVED'",Integer.class));
    }
    @Test void snapshotAndDecisionAuditAreImmutable() throws Exception {
        String account=open("alice","0.00");var app=submit(account,"snapshot");loanJdbc.update("update loan_products set annual_interest_rate=24");assertEquals(200,approve(app,operator()).status());
        assertEquals(new BigDecimal("12.0000"),loanJdbc.queryForObject("select annual_interest_rate from loans",BigDecimal.class));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,() -> loanJdbc.update("update loan_decision_audit set actor_subject='tampered'"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,() -> loanJdbc.update("update loan_applications set monthly_payment=1"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,() -> loanJdbc.update("update loans set remaining_principal=0"));
    }
}
