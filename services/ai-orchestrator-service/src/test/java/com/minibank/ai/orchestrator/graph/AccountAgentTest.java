package com.minibank.ai.orchestrator.graph;
import com.minibank.ai.tools.*;
import com.minibank.ai.BankingContracts.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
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
 @Test void sumOfLastFiveUsesExactAggregationInsteadOfListingRows(){
  var rows=java.util.stream.Stream.of("77.00","45.00","12.00","123.00","33.00").map(a->new Transaction("DEBIT",new BigDecimal(a),"AZN",Instant.parse("2026-11-08T12:00:00Z"))).toList();
  when(api.transactions(any(),eq(A),eq(0),eq(20))).thenReturn(new Transactions(rows,0,20,5));
  var result=new AccountAgent().answer("sum of last 5 transaction",AccountAgent.Context.empty(),tools);
  assertEquals("OK",result.answer().status());assertTrue(result.answer().displayText().contains("DEBIT 290.00 AZN"));assertTrue(result.answer().displayText().contains("net -290.00 AZN"));assertTrue(result.answer().transactions().isEmpty());
  verify(api,never()).transactions(any(),any(),eq(0),eq(5));
 }
 @Test void sumsExplicitSecondAccountInsteadOfRememberedFirst(){
  when(api.balances(any())).thenReturn(List.of(first,second));
  when(api.transactions(any(),eq(B),eq(0),eq(20))).thenReturn(new Transactions(List.of(new Transaction("CREDIT",new BigDecimal("42.00"),"AZN",Instant.parse("2026-11-08T12:00:00Z"))),0,20,1));
  for(String request:List.of("sum of last 5 transactions for account-2","sum of last 5 transactions for account number 2","sum of last 5 transactions for account #2","sum of last 5 transactions for my 2nd account","sum of last 5 transactions for second account","sum of last 5 transactions for account ending 5678")){
   var result=new AccountAgent().answer(request,new AccountAgent.Context(A,"SUM","en"),tools);
   assertEquals("OK",result.answer().status(),request);assertEquals(B,result.context().accountId(),request);assertTrue(result.answer().displayText().contains("CREDIT 42.00 AZN"),request);assertEquals("account-2",result.answer().accounts().getFirst().accountRef());
  }
  verify(api,never()).transactions(any(),eq(A),anyInt(),anyInt());
 }
 @Test void accountSwitchFollowupSumsOtherAccount(){
  when(api.balances(any())).thenReturn(List.of(first,second));
  when(api.transactions(any(),eq(B),eq(0),eq(20))).thenReturn(new Transactions(List.of(),0,20,0));
  for(String request:List.of("account-2","what about my other account?")){
   var result=new AccountAgent().answer(request,new AccountAgent.Context(A,"SUM","en"),tools);
   assertEquals("OK",result.answer().status());assertEquals(B,result.context().accountId());
  }
  verify(api,never()).transactions(any(),eq(A),anyInt(),anyInt());
 }
 @Test void unknownExplicitAccountNeverFallsBackToRememberedFirst(){
  when(api.balances(any())).thenReturn(List.of(first,second));
  for(String request:List.of("sum of last 5 transactions for account number 99","sum of last 5 transactions for third account","sum of last 5 transactions for account ending 9999")){
   var result=new AccountAgent().answer(request,new AccountAgent.Context(A,"SUM","en"),tools);
   assertTrue(result.answer().selectionRequired(),request);
  }
  verify(api,never()).transactions(any(),any(),anyInt(),anyInt());
 }
 @Test void newUnnamedSumAsksWhichAccountEvenAfterPreviousSelection(){
  when(api.balances(any())).thenReturn(List.of(first,second));
  var result=new AccountAgent().answer("sum of last 5 transactions",new AccountAgent.Context(A,"SUM","en"),tools);
  assertEquals("SELECTION_REQUIRED",result.answer().status());assertEquals(2,result.answer().accounts().size());
  assertTrue(result.answer().displayText().contains("Which account?"));
  verify(api,never()).transactions(any(),any(),anyInt(),anyInt());
  when(api.transactions(any(),eq(B),eq(0),eq(20))).thenReturn(new Transactions(List.of(),0,20,0));
  var selected=new AccountAgent().answer("account-2",result.context(),tools);
  assertEquals("OK",selected.answer().status());assertEquals(B,selected.context().accountId());assertTrue(selected.answer().displayText().contains("net 0.00 AZN"));
 }
 @Test void actualLangChainToolRequestExecutesAndAmountsComeOnlyFromApi(){ChatModel model=mock(ChatModel.class);when(model.chat(any(ChatRequest.class))).thenAnswer(call->{ChatRequest req=call.getArgument(0);String method=req.toolSpecifications().getFirst().name();String args=method.equals("getMyAccounts")?"{}":"{\"accountId\":\""+A+"\"}";return ChatResponse.builder().aiMessage(AiMessage.from(ToolExecutionRequest.builder().name(method).arguments(args).build())).build();});var outcome=new AccountAgent(model).answer("What is my balance?",AccountAgent.Context.empty(),tools);assertEquals("OK",outcome.answer().status());assertTrue(outcome.answer().displayText().contains("750.10 AZN"));assertFalse(outcome.answer().displayText().contains(A.toString()));assertEquals("**** 1234",outcome.answer().accounts().getFirst().maskedAccountNumber());verify(api).account(any(),eq(A));verify(model,times(2)).chat(any(ChatRequest.class));}
 @Test void listsActualStatusesAndAsksForSelectionWithMultipleAccounts(){when(api.balances(any())).thenReturn(List.of(second,first));var agent=new AccountAgent();var list=agent.answer("Show my accounts",AccountAgent.Context.empty(),tools);assertEquals(2,list.answer().accounts().size());assertTrue(list.answer().displayText().contains("BLOCKED"));var balance=agent.answer("What is my balance?",AccountAgent.Context.empty(),tools);assertTrue(balance.answer().selectionRequired());assertEquals("SELECTION_REQUIRED",balance.answer().status());verify(api,never()).account(any(),any());}
 @Test void selectionAndOtherAccountFollowupsAreBoundToFreshOwnedInventory(){when(api.balances(any())).thenReturn(List.of(first,second));var agent=new AccountAgent();var firstResult=agent.answer("balance for first account",AccountAgent.Context.empty(),tools);assertEquals(A,firstResult.context().accountId());var other=agent.answer("What about my other account?",firstResult.context(),tools);assertEquals(B,other.context().accountId());assertTrue(other.answer().displayText().contains("250.00 AZN"));when(api.balances(any())).thenReturn(List.of(first,second,new Balance(UUID.randomUUID(),"AZN",BigDecimal.ZERO,"ACTIVE")));assertTrue(agent.answer("other account",firstResult.context(),tools).answer().selectionRequired());}
 @Test void azerbaijaniTransactionsAndEmptyHistoryAreSupported(){var tx=new Transaction("DEBIT",new BigDecimal("12.30"),"AZN",Instant.parse("2026-11-03T10:00:00Z"));when(api.transactions(any(),eq(A),eq(0),eq(5))).thenReturn(new Transactions(List.of(tx),0,5,1));var agent=new AccountAgent();var result=agent.answer("Son 5 əməliyyat",AccountAgent.Context.empty(),tools);assertEquals("az",result.context().language());assertEquals("12.30",result.answer().transactions().getFirst().amount());verify(api).transactions(any(),eq(A),eq(0),eq(5));when(api.transactions(any(),eq(A),eq(0),eq(5))).thenReturn(new Transactions(List.of(),0,5,0));assertTrue(agent.answer("Son 5 əməliyyat",AccountAgent.Context.empty(),tools).answer().displayText().contains("Əməliyyat tapılmadı"));}
 @Test void unauthorizedExplicitAccountNeverBecomesSelected(){UUID victim=UUID.randomUUID();when(api.account(any(),eq(victim))).thenThrow(new BankingCallException(Status.NOT_FOUND,"BANK_RESOURCE_NOT_FOUND"));var result=new AccountAgent().answer("balance for "+victim,AccountAgent.Context.empty(),tools);assertEquals("NOT_FOUND",result.answer().status());assertNull(result.context().accountId());assertTrue(result.answer().accounts().isEmpty());assertFalse(result.answer().displayText().contains(victim.toString()));}
 @Test void emptyUnavailableAndMissingBackendDataNeverFabricateBalance(){var agent=new AccountAgent();when(api.balances(any())).thenReturn(List.of());assertEquals("EMPTY",agent.answer("my balance",AccountAgent.Context.empty(),tools).answer().status());when(api.balances(any())).thenThrow(new BankingCallException(Status.UNAVAILABLE,"BANK_UNAVAILABLE"));var unavailable=agent.answer("my balance",AccountAgent.Context.empty(),tools);assertEquals("UNAVAILABLE",unavailable.answer().status());assertTrue(unavailable.answer().accounts().isEmpty());doReturn(List.of(first)).when(api).balances(any());when(api.account(any(),eq(A))).thenReturn(null);assertEquals("UNAVAILABLE",agent.answer("my balance",AccountAgent.Context.empty(),tools).answer().status());}
 @Test void maliciousModelToolArgumentsCannotReadOtherAccountsOrMutate(){ChatModel model=mock(ChatModel.class);when(model.chat(any(ChatRequest.class))).thenReturn(ChatResponse.builder().aiMessage(AiMessage.from(ToolExecutionRequest.builder().name("createTransfer").arguments("{\"customerId\":\"attacker\"}").build())).build());assertEquals("OK",new AccountAgent(model).answer("balance",AccountAgent.Context.empty(),tools).answer().status());verify(api).account(any(),eq(A));verify(api,never()).transfer(any(),any(),any());verify(api,never()).account(any(),eq(B));}
 @Test void outOfRangeLimitsAndUnknownOrdinalsAskOrRejectWithoutExtraRead(){var agent=new AccountAgent();assertEquals("INVALID",agent.answer("last 21 transactions",AccountAgent.Context.empty(),tools).answer().status());assertTrue(agent.answer("balance account-99",AccountAgent.Context.empty(),tools).answer().selectionRequired());verify(api,never()).transactions(any(),any(),anyInt(),anyInt());}
 @Test void validButIncorrectModelClarificationCannotLoseAccountFollowup(){var router=new IntentRouter(m->"{\"intents\":[\"CLARIFICATION\"]}",1);assertEquals(List.of(Intent.ACCOUNT),router.route("What about my other account?","Previous topics: [ACCOUNT]"));}
 @Test void multilingualFallbackAndAccountFollowupsRouteToSupervisorAccount(){var router=new IntentRouter(m->"bad json",1);assertEquals(List.of(Intent.ACCOUNT),router.route("Balansımı göstər"));assertEquals(List.of(Intent.ACCOUNT),router.route("Son 5 əməliyyat"));assertEquals(List.of(Intent.ACCOUNT),router.route("What about my other one?","Previous topics: [ACCOUNT]"));}
}
