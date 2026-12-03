package com.minibank.loan;

import java.util.*;
import java.util.concurrent.*;
import java.math.BigDecimal;
import java.time.Instant;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import com.minibank.foundation.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringJUnitConfig(LoanWorkflowTest.Config.class)
class LoanWorkflowTest {
    static final UUID PRODUCT=UUID.fromString("70000000-0000-4000-8000-000000000001"),ACCOUNT=UUID.fromString("11111111-1111-4111-8111-111111111111");
    static UUID customer(String subject) { return UUID.nameUUIDFromBytes(subject.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    public static class SnakeCase extends org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl {
        @Override public org.hibernate.boot.model.naming.Identifier toPhysicalColumnName(org.hibernate.boot.model.naming.Identifier name,org.hibernate.engine.jdbc.env.spi.JdbcEnvironment env) {
            return org.hibernate.boot.model.naming.Identifier.toIdentifier(name.getText().replaceAll("([a-z0-9])([A-Z])","$1_$2").toLowerCase(Locale.ROOT),name.isQuoted());
        }
    }
    @org.springframework.boot.test.context.TestConfiguration @EnableTransactionManagement @EnableMethodSecurity @EnableJpaRepositories(basePackageClasses=LoanRepository.class)
    static class Config {
        @Bean DataSource dataSource() throws Exception {
            // H2 binds CHECK constraints to the session that created them, so the migrating connection must stay pooled.
            var ds=new com.zaxxer.hikari.HikariDataSource();ds.setJdbcUrl("jdbc:h2:mem:loan-workflow;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
            try(var c=ds.getConnection()) {var db=liquibase.database.DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new liquibase.database.jvm.JdbcConnection(c));new liquibase.Liquibase("db/changelog/db.changelog-master.yaml",new liquibase.resource.ClassLoaderResourceAccessor(),db).update(new liquibase.Contexts(),new liquibase.LabelExpression());}return ds;
        }
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource ds) {
            var f=new LocalContainerEntityManagerFactoryBean();f.setDataSource(ds);f.setPackagesToScan("com.minibank.loan");f.setJpaVendorAdapter(new HibernateJpaVendorAdapter());f.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.physical_naming_strategy",SnakeCase.class.getName()));return f;
        }
        @Bean JpaTransactionManager transactionManager(jakarta.persistence.EntityManagerFactory f) {return new JpaTransactionManager(f);}
        @Bean JdbcTemplate jdbc(DataSource ds) {return new JdbcTemplate(ds);}
        @Bean FakeAccount account() {return new FakeAccount();}
        @Bean CustomerIdentityResolver identities(FakeAccount a) {return subject -> {if(a.blocked)throw new ApiProblem(403,"CUSTOMER_BLOCKED","Customer blocked");return customer(subject);};}
        @Bean CustomerAccess customers(CustomerIdentityResolver r) {return new CustomerAccess(r);}
        @Bean CustomerEligibilityClient eligibility(FakeAccount a) {return id -> {if(a.blocked)throw new ApiProblem(403,"CUSTOMER_BLOCKED","Customer blocked");};}
        @Bean LoanTransactions transactions(LoanApplicationRepository a,LoanProductRepository p,LoanRepository l,LoanAuditRepository audit,JdbcTemplate j) {return new LoanTransactions(a,p,l,audit,j);}
        @Bean LoanDisbursementProcessor processor(LoanTransactions t,FakeAccount a) {return new LoanDisbursementProcessor(t,a);}
        @Bean LoanService loans(LoanProductRepository p,LoanApplicationRepository a,LoanRepository l,LoanAuditRepository audit,CustomerAccess c,CustomerIdentityResolver i,CustomerEligibilityClient e,FakeAccount account,LoanTransactions t,LoanDisbursementProcessor processor) {return new LoanService(p,a,l,audit,c,i,e,account,t,processor);}
    }
    static class FakeAccount implements LoanAccountClient {
        enum Mode { NORMAL, LOST_RESPONSE, OUTCOME_DOWN, BEFORE_POST, AUTH_ONLY, REJECT }
        volatile Mode mode=Mode.NORMAL;volatile boolean readDown,blocked;volatile UUID owner=customer("alice");volatile String status="ACTIVE";
        final Map<UUID,Outcome> outcomes=new HashMap<>();int credits;
        public Eligibility eligibility(UUID id) {return new Eligibility(id,owner,"AZN",status);}
        public synchronized Optional<Outcome> outcome(UUID id) {if(readDown)throw new IllegalStateException("Outcome timeout");return Optional.ofNullable(outcomes.get(id));}
        public synchronized void post(DisbursementWork w) {
            if(outcomes.containsKey(w.operationId()) && !"AUTHORIZED".equals(outcomes.get(w.operationId()).status()))return;
            if(mode==Mode.BEFORE_POST)throw new IllegalStateException("Connection failed before authorization");
            if(mode==Mode.AUTH_ONLY) {outcomes.put(w.operationId(),new Outcome(w.operationId(),w.applicationId(),"AUTHORIZED",null,null,null,null));throw new IllegalStateException("Uncertain posting");}
            if(mode==Mode.REJECT) {outcomes.put(w.operationId(),new Outcome(w.operationId(),w.applicationId(),"REJECTED",409,"ACCOUNT_INACTIVE","Account inactive",null));throw new IllegalStateException("Rejection response");}
            credits++;var op=new Operation(w.operationId(),w.applicationId(),"LOAN_DISBURSEMENT","POSTED",Instant.now(),List.of(new Entry(w.accountId(),"CREDIT",w.amount(),"AZN")));
            outcomes.put(w.operationId(),new Outcome(w.operationId(),w.applicationId(),"POSTED",null,null,null,op));
            if(mode==Mode.OUTCOME_DOWN) {readDown=true;throw new IllegalStateException("Response lost after commit");}
            if(mode==Mode.LOST_RESPONSE)throw new IllegalStateException("Response lost");
        }
        synchronized void reset() {mode=Mode.NORMAL;readDown=false;blocked=false;owner=customer("alice");status="ACTIVE";outcomes.clear();credits=0;}
    }
    @Autowired LoanService service;@Autowired LoanTransactions transactions;@Autowired LoanDisbursementProcessor processor;@Autowired FakeAccount account;@Autowired JdbcTemplate jdbc;
    Jwt user(String subject,String role) {return Jwt.withTokenValue("memory-only-test-token").header("alg","RS256").subject(subject).claim("realm_access",Map.of("roles",List.of(role))).claim("resource_access",Map.of("minibank-api",Map.of("roles",role.equals("CUSTOMER")?Set.of("loans:apply"):Set.of("loans:approve","customers:read")))).claim("scope",role.equals("CUSTOMER")?"loans:apply":"loans:approve customers:read").claim("assigned_customer_ids",role.equals("CUSTOMER")?List.of():List.of(customer("alice").toString())).build();}
    Jwt staff(String role) {SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("staff",null,List.of(new SimpleGrantedAuthority("ROLE_"+role),new SimpleGrantedAuthority("PERM_loans:approve"),new SimpleGrantedAuthority("SCOPE_loans:approve"))));return user(role.toLowerCase(),role);}
    CreateLoanApplicationRequest body() {return new CreateLoanApplicationRequest(PRODUCT,ACCOUNT,new BigDecimal("1000.00"),12);}
    LoanApplicationResponse submit(String key) {return service.submit(body(),key,user("alice","CUSTOMER"));}
    int count(String table) {return jdbc.queryForObject("select count(*) from "+table,Integer.class);}
    @BeforeEach void reset() {jdbc.execute("alter table loan_decision_audit drop constraint if exists test_audit_failure");jdbc.update("delete from loan_decision_audit");jdbc.update("delete from loans");jdbc.update("delete from loan_applications");jdbc.update("delete from loan_submission_locks");jdbc.update("update loan_products set active=true,annual_interest_rate=12 where id=?",PRODUCT);account.reset();staff("BANK_OPERATOR");}
    @AfterEach void clear() {SecurityContextHolder.clearContext();}
    @Test void approvalDisbursesOnceAndPreservesQuotedRate() {
        var app=submit("snapshot");assertEquals(new BigDecimal("88.85"),app.monthlyPayment());jdbc.update("update loan_products set annual_interest_rate=24 where id=?",PRODUCT);
        assertEquals(ApplicationStatus.DISBURSED,service.approve(app.id(),staff("BANK_OPERATOR")).status());service.approve(app.id(),staff("ADMIN"));
        var loan=service.loans(user("alice","CUSTOMER"),0,10).items().getFirst();assertEquals(new BigDecimal("12.0000"),loan.annualInterestRate());assertEquals(new BigDecimal("1000.00"),loan.remainingPrincipal());
        assertEquals(1,account.credits);assertEquals(1,count("loans"));assertEquals(3,count("loan_decision_audit"));
    }
    @Test void adminCanApproveButCustomerAndUnscopedOperatorCannot() {
        var app=submit("roles");staff("CUSTOMER");assertThrows(org.springframework.security.access.AccessDeniedException.class,() -> service.approve(app.id(),user("alice","CUSTOMER")));assertThrows(org.springframework.security.access.AccessDeniedException.class,() -> service.reject(app.id(),"Cannot reject",user("alice","CUSTOMER")));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("operator",null,List.of(new SimpleGrantedAuthority("ROLE_BANK_OPERATOR"),new SimpleGrantedAuthority("PERM_loans:approve"))));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,() -> service.approve(app.id(),user("operator","BANK_OPERATOR")));
        assertEquals(ApplicationStatus.DISBURSED,service.approve(app.id(),staff("ADMIN")).status());
    }
    @Test void rejectionIsAuditedAndCannotLaterBeApproved() {
        var app=submit("reject");service.reject(app.id(),"Not eligible",staff("BANK_OPERATOR"));service.reject(app.id(),"Not eligible",staff("ADMIN"));
        assertThrows(LoanProblem.class,() -> service.approve(app.id(),staff("BANK_OPERATOR")));assertEquals(0,account.credits);assertEquals(2,count("loan_decision_audit"));
    }
    @Test void invalidProductTermsForeignAccountAndBlockedCustomersAreRejected() {
        assertThrows(LoanProblem.class,() -> service.submit(new CreateLoanApplicationRequest(PRODUCT,ACCOUNT,new BigDecimal("1.00"),12),"amount",user("alice","CUSTOMER")));
        assertThrows(LoanProblem.class,() -> service.submit(new CreateLoanApplicationRequest(PRODUCT,ACCOUNT,new BigDecimal("1000.00"),1),"term",user("alice","CUSTOMER")));
        account.owner=customer("bob");assertThrows(LoanProblem.class,() -> submit("foreign"));account.owner=customer("alice");account.status="BLOCKED";assertThrows(LoanProblem.class,() -> submit("blocked-account"));account.status="ACTIVE";
        account.blocked=true;assertThrows(ApiProblem.class,() -> submit("blocked-customer"));assertEquals(0,count("loan_applications"));
    }
    @Test void blockedCustomerCannotReceiveApprovalAndExistingDecisionIsUntouched() {
        var app=submit("block-after-submit");account.blocked=true;assertThrows(ApiProblem.class,() -> service.approve(app.id(),staff("BANK_OPERATOR")));
        assertEquals("SUBMITTED",jdbc.queryForObject("select status from loan_applications where id=?",String.class,app.id()));assertEquals(1,count("loan_decision_audit"));
    }
    @Test void duplicateSubmissionsAndChangedPayloadsAreSeparated() {
        var a=submit("same");assertEquals(a.id(),submit("same").id());
        assertThrows(LoanProblem.class,() -> service.submit(new CreateLoanApplicationRequest(PRODUCT,ACCOUNT,new BigDecimal("2000.00"),12),"same",user("alice","CUSTOMER")));assertEquals(1,count("loan_applications"));
    }
    @Test void lostResponseAndUnavailableReceiptRemainApprovedUntilReconciled() {
        var app=submit("unknown");account.mode=FakeAccount.Mode.OUTCOME_DOWN;var pending=service.approve(app.id(),staff("BANK_OPERATOR"));assertEquals(ApplicationStatus.APPROVED,pending.status());assertEquals(0,count("loans"));
        account.readDown=false;processor.advance(app.id());assertEquals(ApplicationStatus.DISBURSED,service.application(app.id(),user("alice","CUSTOMER")).status());assertEquals(1,account.credits);
    }
    @Test void approvedButNeverPostedWorkResumesWithoutHumanToken() {
        var app=submit("before-post");account.mode=FakeAccount.Mode.BEFORE_POST;service.approve(app.id(),staff("BANK_OPERATOR"));SecurityContextHolder.clearContext();account.mode=FakeAccount.Mode.NORMAL;processor.advance(app.id());assertEquals(1,account.credits);assertEquals(1,count("loans"));
    }
    @Test void terminalRejectedPostingCannotBecomeALaterCreditOrDecisionRejection() {
        var app=submit("funding-rejected");account.mode=FakeAccount.Mode.REJECT;var failed=service.approve(app.id(),staff("BANK_OPERATOR"));assertEquals(ApplicationStatus.APPROVED,failed.status());assertEquals(DisbursementStatus.FAILED,failed.disbursementStatus());
        account.mode=FakeAccount.Mode.NORMAL;processor.advance(app.id());assertEquals(0,account.credits);assertThrows(LoanProblem.class,() -> service.reject(app.id(),"Cancel",staff("ADMIN")));
    }
    @Test void failedAuditWriteRollsBackLoanCreationAndCanRecoverFromReceipt() {
        var app=submit("local-rollback");jdbc.execute("alter table loan_decision_audit add constraint test_audit_failure check(action<>'DISBURSED')");
        assertEquals(ApplicationStatus.APPROVED,service.approve(app.id(),staff("BANK_OPERATOR")).status());assertEquals(0,count("loans"));
        jdbc.execute("alter table loan_decision_audit drop constraint test_audit_failure");processor.advance(app.id());assertEquals(1,count("loans"));assertEquals(1,account.credits);
    }
    @Test void concurrentApprovalsProduceOneDecisionCreditAndLoan() throws Exception {
        var app=submit("concurrent");try(var pool=Executors.newFixedThreadPool(6)) {
            var tasks=new ArrayList<Future<?>>();for(int i=0;i<6;i++)tasks.add(pool.submit(() -> {try {service.approve(app.id(),staff("BANK_OPERATOR"));}finally {SecurityContextHolder.clearContext();}}));
            for(var task:tasks)task.get(30,TimeUnit.SECONDS);
        }
        assertEquals(1,account.credits);assertEquals(1,count("loans"));assertEquals(1,jdbc.queryForObject("select count(*) from loan_decision_audit where action='APPROVED'",Integer.class));
    }
    @Test void ownershipAndPagingPreventReadingOtherCustomersApplicationsLoansOrAudit() {
        var app=submit("paging");service.approve(app.id(),staff("BANK_OPERATOR"));
        assertThrows(LoanProblem.class,() -> service.application(app.id(),user("bob","CUSTOMER")));assertEquals(0,service.applications(user("bob","CUSTOMER"),0,10).totalElements());
        assertThrows(LoanProblem.class,() -> service.audit(app.id(),user("bob","CUSTOMER"),0,10));assertEquals(1,service.applications(user("alice","CUSTOMER"),0,1).totalElements());
        assertThrows(LoanProblem.class,() -> service.products(user("alice","CUSTOMER"),0,101));assertThrows(LoanProblem.class,() -> service.applications(user("alice","CUSTOMER"),Integer.MAX_VALUE,100));assertEquals(3,service.audit(app.id(),user("alice","CUSTOMER"),0,10).totalElements());
    }
}
