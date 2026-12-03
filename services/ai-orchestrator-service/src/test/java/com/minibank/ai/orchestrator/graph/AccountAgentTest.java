package com.minibank.ai.orchestrator.graph;
import com.minibank.ai.tools.*;
import com.minibank.ai.BankingContracts.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class AccountAgentTest {
 static final UUID A=UUID.fromString("00000000-0000-0000-0000-000000000001"),B=UUID.fromString("00000000-0000-0000-0000-000000000002");
 BankingApiClient api;AccountTools tools;
 Balance first=new Balance(A,"AZN",new BigDecimal("750.10"),"ACTIVE","**** 1234"),second=new Balance(B,"AZN",new BigDecimal("250.00"),"BLOCKED","**** 5678");
 @BeforeEach void setup(){api=mock(BankingApiClient.class);UUID customer=UUID.randomUUID();when(api.identity(any(),any())).thenReturn(new BankingApiClient.Identity("alice",customer));var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("fixture").header("alg","none").subject("alice").claim("realm_access",Map.of("roles",List.of("CUSTOMER"))).claim("resource_access",Map.of("minibank-api",Map.of("roles",List.of("accounts:read")))).claim("scope","accounts:read").build();var factory=new BankingToolsFactory(api,new ToolAuthorizationPolicy(false));tools=factory.reads(factory.resolve(jwt,"trace")).accounts();when(api.balances(any())).thenReturn(List.of(first));when(api.account(any(),eq(A))).thenReturn(first);when(api.account(any(),eq(B))).thenReturn(second);}
 static String reading(String query,String account,Integer limit){return "{\"query\":\""+query+"\",\"account\":"+(account==null?null:"\""+account+"\"")+",\"limit\":"+limit+"}";}
 AccountAgent.Outcome ask(String query,String account,Integer limit,AccountAgent.Context previous){return ask("message",query,account,limit,previous);}
 AccountAgent.Outcome ask(String message,String query,String account,Integer limit,AccountAgent.Context previous){return new AccountAgent((i,m)->reading(query,account,limit)).answer(message,previous,tools);}
 static final AccountAgent.Context NEW=AccountAgent.Context.empty();
 static Transactions page(String direction,String... amounts){return new Transactions(Arrays.stream(amounts).map(a->new Transaction(direction,new BigDecimal(a),"AZN",Instant.parse("2026-11-08T12:00:00Z"))).toList(),0,20,amounts.length);}
 @Test void amountsAndMasksComeOnlyFromTheBank(){
  var result=ask("BALANCE",null,null,NEW);assertEquals("OK",result.answer().status());assertTrue(result.answer().displayText().contains("750.10 AZN"));
  assertFalse(result.answer().displayText().contains(A.toString()));assertEquals("**** 1234",result.answer().accounts().getFirst().maskedAccountNumber());verify(api).account(any(),eq(A));
 }
 @Test void listsAccountsAndAsksForSelectionWithMultipleAccounts(){
  when(api.balances(any())).thenReturn(List.of(second,first));
  var list=ask("LIST",null,null,NEW);assertEquals(2,list.answer().accounts().size());assertTrue(list.answer().displayText().contains("BLOCKED"));
  var balance=ask("BALANCE",null,null,NEW);assertTrue(balance.answer().selectionRequired());verify(api,never()).account(any(),any());
  assertEquals("BALANCE",ask("SAME","account-1",null,list.context()).context().query());
 }
 @Test void everyReferenceFormSelectsOnlyAnOwnedAccount(){
  when(api.balances(any())).thenReturn(List.of(first,second));var remembered=new AccountAgent.Context(A,"BALANCE","en");
  for(String reference:List.of("account-2","5678","OTHER"))assertEquals(B,ask("BALANCE",reference,null,remembered).context().accountId(),reference);
  assertEquals(B,ask("balance for "+B,"BALANCE","ID1",null,remembered).context().accountId());
  for(String reference:Arrays.asList(null,"CURRENT"))assertEquals(A,ask("BALANCE",reference,null,remembered).context().accountId());
  for(String reference:List.of("account-99","9999","account-0","anything"))assertTrue(ask("BALANCE",reference,null,remembered).answer().selectionRequired(),reference);
  when(api.balances(any())).thenReturn(List.of(first,second,new Balance(UUID.randomUUID(),"AZN",BigDecimal.ZERO,"ACTIVE")));
  assertTrue(ask("BALANCE","OTHER",null,remembered).answer().selectionRequired());
 }
 @Test void anotherCustomersAccountIsNeverReadOrSelected(){
  UUID victim=UUID.randomUUID();var result=ask("balance for "+victim,"BALANCE","ID1",null,NEW);
  assertEquals("NOT_FOUND",result.answer().status());assertNull(result.context().accountId());assertFalse(result.answer().displayText().contains(victim.toString()));verify(api,never()).account(any(),eq(victim));
 }
 @Test void identifiersAreHiddenFromTheModel(){
  new AccountAgent((instructions,message)->{assertEquals("balance for ID1",message);return reading("BALANCE","ID1",null);}).answer("balance for "+A,NEW,tools);verify(api).account(any(),eq(A));
 }
 @Test void accountButtonContinuesThePendingQuery(){
  when(api.balances(any())).thenReturn(List.of(first,second));when(api.transactions(any(),eq(B),eq(0),eq(5))).thenReturn(page("DEBIT","12.30"));
  var question=ask("TRANSACTIONS",null,null,new AccountAgent.Context(null,"BALANCE","az"));assertTrue(question.answer().displayText().contains("Hansı hesab"));
  var result=ask("SAME","account-2",null,question.context());assertEquals("12.30",result.answer().transactions().getFirst().amount());assertEquals("az",result.context().language());
 }
 @Test void limitsAreBoundedAndUnsupportedFiltersAreDeclined(){
  for(int limit:new int[]{0,-5,21})assertEquals("INVALID",ask("TRANSACTIONS",null,limit,NEW).answer().status());
  var previous=new AccountAgent.Context(A,"BALANCE","en");var result=ask("UNSUPPORTED",null,null,previous);assertEquals("INVALID",result.answer().status());assertEquals(previous,result.context());
  verify(api,never()).transactions(any(),any(),anyInt(),anyInt());
 }
 @Test void sumsAreExactAndCoverTheRequestedTransactions(){
  when(api.transactions(any(),eq(A),eq(0),eq(20))).thenReturn(page("DEBIT","77.00","45.00","12.00","123.00","33.00","1000.00"));
  assertTrue(ask("SUM",null,5,NEW).answer().displayText().contains("Last 5 transactions: CREDIT 0.00 AZN; DEBIT 290.00 AZN; net -290.00 AZN"));
  assertTrue(ask("SUM",null,null,NEW).answer().displayText().contains("All transactions (6): CREDIT 0.00 AZN; DEBIT 1290.00 AZN"));
 }
 @Test void aTotalWithoutAnAccountCoversAllOfThemAndIsNeverPartial(){
  when(api.balances(any())).thenReturn(List.of(first,second));var remembered=new AccountAgent.Context(A,"SUM","az");
  when(api.transactions(any(),eq(A),eq(0),eq(20))).thenReturn(page("DEBIT","3.00"));when(api.transactions(any(),eq(B),eq(0),eq(20))).thenReturn(page("CREDIT","42.00"));
  String text=ask("SUM",null,null,remembered).answer().displayText();assertTrue(text.contains("account-1 (**** 1234)\nBütün əməliyyatlar (1): mədaxil 0.00 AZN; məxaric 3.00 AZN"),text);assertTrue(text.contains("account-2 (**** 5678)\nBütün əməliyyatlar (1): mədaxil 42.00 AZN"),text);
  assertEquals(B,ask("SAME","account-2",null,remembered).context().accountId());
  when(api.transactions(any(),eq(B),eq(0),eq(20))).thenThrow(new BankingCallException(Status.UNAVAILABLE,"BANK_UNAVAILABLE"));
  var failed=ask("SUM",null,null,remembered);assertEquals("UNAVAILABLE",failed.answer().status());assertFalse(failed.answer().displayText().contains("account-1"));
 }
 @Test void emptyUnavailableAndMissingBackendDataNeverFabricateBalance(){
  when(api.balances(any())).thenReturn(List.of());assertEquals("EMPTY",ask("BALANCE",null,null,NEW).answer().status());
  when(api.balances(any())).thenThrow(new BankingCallException(Status.UNAVAILABLE,"BANK_UNAVAILABLE"));assertEquals("UNAVAILABLE",ask("BALANCE",null,null,NEW).answer().status());
  doReturn(List.of(first)).when(api).balances(any());when(api.account(any(),eq(A))).thenReturn(null);assertEquals("UNAVAILABLE",ask("BALANCE",null,null,NEW).answer().status());
 }
 @Test void unusableModelOutputNeverReachesTheBank(){
  for(String output:List.of("not json","{}",reading("TRANSFER",null,null),"{\"query\":\"LIST\",\"account\":null,\"limit\":\"2\"}","{\"query\":\"LIST\",\"account\":null,\"limit\":null,\"customerId\":1}",reading("LIST",null,null)+" extra"))
   assertThrows(IllegalStateException.class,()->new AccountAgent((i,m)->output).answer("my balance",NEW,tools),output);
  verify(api,never()).balances(any());
 }
}
