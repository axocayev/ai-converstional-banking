package com.minibank.deposit;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import com.minibank.deposit.DepositModels.*;
import com.minibank.foundation.CustomerIdentityResolver;
import com.minibank.security.testing.JwtFixture;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
@Tag("postgres") @Testcontainers @SpringBootTest @ActiveProfiles("test") @Import(DepositPostgresTest.Keys.class)
class DepositPostgresTest {
 @Container static final PostgreSQLContainer DB=new PostgreSQLContainer("postgres:17.6-alpine").withDatabaseName("deposit_test").withUsername("test").withPassword(UUID.randomUUID().toString());
 @DynamicPropertySource static void database(DynamicPropertyRegistry r){r.add("spring.datasource.url",DB::getJdbcUrl);r.add("spring.datasource.username",DB::getUsername);r.add("spring.datasource.password",DB::getPassword);}
 @TestConfiguration static class Keys {@Bean @Primary JwtDecoder decoder(){return JwtFixture.decoder("deposit-service");}}
 @Autowired DepositStore store;@Autowired DepositFunding funding;@Autowired JdbcTemplate jdbc;
 @MockitoBean CustomerIdentityResolver identities;@MockitoBean DepositAccountClient accountClient;
 @BeforeEach void reset(){jdbc.execute("TRUNCATE deposit_outbox,deposit_accounts,deposit_applications CASCADE");when(identities.resolve(org.mockito.ArgumentMatchers.anyString())).thenAnswer(c->JwtFixture.customerId(c.getArgument(0)));}
 Application create(String key){UUID source=UUID.randomUUID();return store.create("alice",JwtFixture.customerId("alice"),new Request(UUID.fromString("11111111-0000-4000-8000-000000000001"),source,new BigDecimal("100.00"),6),key,store.product(UUID.fromString("11111111-0000-4000-8000-000000000001")));}
 Outcome posted(Application a){Instant at=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);return new Outcome(a.operationId(),a.id(),"POSTED",null,null,null,
  new Operation(a.operationId(),a.id(),"DEPOSIT_FUNDING","POSTED",at,List.of(new Entry(a.sourceAccountId(),"DEBIT",a.amount(),"AZN"))),
  new Liability(UUID.randomUUID(),a.id(),a.customerId(),a.sourceAccountId(),a.operationId(),"CREDIT",a.amount(),"AZN",at));}
 @Test void confirmedFundingActivatesOnceAndStoresOutbox(){var a=create("confirmed");when(accountClient.outcome(a.operationId())).thenReturn(Optional.of(posted(a)));
  var completed=funding.advance(a.id(),null);assertEquals("FUNDED",completed.status());assertNotNull(completed.depositAccountId());
  var account=store.account(completed.depositAccountId(),a.customerId());assertEquals(new BigDecimal("103.00"),account.expectedMaturityBalance());assertEquals(java.time.LocalDate.now(java.time.ZoneOffset.UTC),account.openingDate());assertEquals(account.openingDate().plusMonths(6),account.maturityDate());assertEquals("ACTIVE",account.status());
  funding.advance(a.id(),null);assertEquals(1,jdbc.queryForObject("select count(*) from deposit_accounts",Integer.class));assertEquals(1,jdbc.queryForObject("select count(*) from deposit_outbox",Integer.class));verify(accountClient,never()).post(any(),any());
 }
 @Test void missingReceiptStaysRequestedAndRejectedReceiptFails(){var unknown=create("unknown");when(accountClient.outcome(unknown.operationId())).thenReturn(Optional.empty());assertEquals("REQUESTED",funding.advance(unknown.id(),null).status());verify(accountClient,never()).post(any(),any());
  var rejected=create("rejected");when(accountClient.outcome(rejected.operationId())).thenReturn(Optional.of(new Outcome(rejected.operationId(),rejected.id(),"REJECTED",409,"INSUFFICIENT_FUNDS","Insufficient funds",null,null)));
  assertEquals("FAILED",funding.advance(rejected.id(),null).status());assertEquals(0,jdbc.queryForObject("select count(*) from deposit_accounts",Integer.class));
 }
 @Test void activatedDepositsNeverCrowdOutPendingReconciliation(){
  for(int i=0;i<20;i++){var done=create("done-"+i);when(accountClient.outcome(done.operationId())).thenReturn(Optional.of(posted(done)));assertNotNull(funding.advance(done.id(),null).depositAccountId());}
  var waiting=create("waiting");assertEquals(List.of(waiting.id()),store.pending());
  var halfway=create("funded-not-activated");jdbc.update("update deposit_applications set status='FUNDED',liability_id=?,funded_at=CURRENT_TIMESTAMP where id=?",UUID.randomUUID(),halfway.id());
  assertEquals(Set.of(waiting.id(),halfway.id()),Set.copyOf(store.pending()));
 }
 @Test void forgedReceiptCannotActivate(){var a=create("forged");var receipt=posted(a);var wrong=new Outcome(receipt.operationId(),receipt.applicationId(),receipt.status(),null,null,null,receipt.operation(),
  new Liability(receipt.liabilityCredit().liabilityId(),a.id(),UUID.randomUUID(),a.sourceAccountId(),a.operationId(),"CREDIT",a.amount(),"AZN",receipt.liabilityCredit().bookingTime()));
  when(accountClient.outcome(a.operationId())).thenReturn(Optional.of(wrong));assertEquals("REQUESTED",funding.advance(a.id(),null).status());assertEquals(0,jdbc.queryForObject("select count(*) from deposit_accounts",Integer.class));
 }
 @Test void lostPostResponseIsRecoveredFromDurableReceiptWithoutReposting(){var a=create("lost-response");
  when(accountClient.outcome(a.operationId())).thenReturn(Optional.empty(),Optional.of(posted(a)));
  doThrow(new org.springframework.web.client.ResourceAccessException("Simulated timeout after commit")).when(accountClient).post(any(),any());
  assertEquals("REQUESTED",funding.advance(a.id(),"Bearer customer-token").status());
  var completed=funding.advance(a.id(),null);assertEquals("FUNDED",completed.status());assertNotNull(completed.depositAccountId());
  verify(accountClient,times(1)).post(any(),any());assertEquals(1,jdbc.queryForObject("select count(*) from deposit_outbox",Integer.class));
 }
}
