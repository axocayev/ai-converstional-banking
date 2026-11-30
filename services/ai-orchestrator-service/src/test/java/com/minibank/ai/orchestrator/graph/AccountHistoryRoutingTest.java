package com.minibank.ai.orchestrator.graph;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.tools.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AccountHistoryRoutingTest {
    @Test void explicitHistoryOverridesTransferAndKnowledgeContextWithoutModelClassification(){
        var router=new IntentRouter(message->{throw new AssertionError("Explicit history does not need classification");},1);
        for(String message:List.of("sum of last 5 transactions for account number 2","sum of last 5 transactions for my 2nd account","sum of last 5 transaction","total of last 5 transactions","Last 5 transactions","Show my last 5 transactions","Show recent transactions for account-1","account-1 transactions","son 5 əməliyyatı göstər","Sonuncu 5 emeliyyati goster")){
            assertEquals(List.of(Intent.ACCOUNT),router.route(message,"Previous topics: [TRANSFER, KNOWLEDGE]"));assertEquals(List.of(Intent.ACCOUNT),IntentRouter.fallback(message));
        }
    }
    @Test void documentCompositeAndTransferRequestsKeepTheirExistingRoutes(){
        for(String message:List.of("What does the document say about transactions?","Show my last 5 transactions and explain the policy","Send 10 AZN from account-1 to a recipient","Last 5 transfers","I want to transfer","account-1"))assertFalse(AccountHistoryQuery.requested(message));
    }
    @Test void twoAccountHistorySelectionNeverInvokesPreparationOrKnowledgeAndPausesTheOldTransferQuestion(){
        UUID customer=UUID.randomUUID(),first=new UUID(0,1),second=new UUID(0,2);
        var api=mock(BankingApiClient.class);when(api.identity(any(),any())).thenReturn(new BankingApiClient.Identity("alice",customer));
        when(api.balances(any())).thenReturn(List.of(new Balance(first,"AZN",BigDecimal.TEN,"ACTIVE","**** 0001"),new Balance(second,"AZN",BigDecimal.ONE,"ACTIVE","**** 0002")));
        when(api.transactions(any(),eq(first),eq(0),eq(5))).thenReturn(new Transactions(List.of(new Transaction("DEBIT",new BigDecimal("3.00"),"AZN",Instant.parse("2026-11-08T12:00:00Z"))),0,5,1));
        var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-only").header("alg","RS256").subject("alice").claim("realm_access",Map.of("roles",List.of("CUSTOMER"))).claim("resource_access",Map.of("minibank-api",Map.of("roles",List.of("accounts:read","transfers:create","knowledge:read")))).claim("scope","accounts:read transfers:create knowledge:read").build();
        var factory=new BankingToolsFactory(api,new ToolAuthorizationPolicy(false));var bound=factory.reads(factory.resolve(jwt,"account-history-test"));
        var identity=new BankingAgentState.Identity(UUID.randomUUID(),"alice",customer);
        var graph=GraphRoutingTest.graph(message->{throw new AssertionError("History or account selection should not use classification");});
        var draft=new TransferAgent.Context("","","","",TransferAgent.Awaiting.SOURCE,"en");
        java.util.function.Function<BankingAgentState,Map<String,Object>> noPreparation=state->{throw new AssertionError("No transfer preparation");};
        java.util.function.Function<BankingAgentState,Map<String,Object>> noKnowledge=state->{throw new AssertionError("No document retrieval");};
        var selection=graph.run(identity,"Last 5 transactions","Previous topics: [TRANSFER, KNOWLEDGE]","account-history-test",bound,AccountAgent.Context.empty(),draft,noPreparation,noKnowledge);
        assertEquals(List.of(Intent.ACCOUNT),selection.intents());assertEquals("SELECTION_REQUIRED",selection.accountAnswer().status());assertEquals("TRANSACTIONS",selection.accountContext().query());assertEquals(TransferAgent.Awaiting.NONE,selection.transferContext().awaiting());assertFalse(selection.<String>value("response").orElseThrow().contains("sender"));
        var history=graph.run(identity,"account-1",selection.conversationSummary(),"account-history-test",bound,selection.accountContext(),selection.transferContext(),noPreparation,noKnowledge);
        assertEquals("OK",history.accountAnswer().status());assertEquals(1,history.accountAnswer().transactions().size());assertTrue(history.<String>value("response").orElseThrow().contains("3.00 AZN"));assertNull(history.transferAction());assertTrue(history.<com.minibank.ai.AnswerVerification>value("knowledgeVerification").isEmpty());
        verify(api).transactions(any(),eq(first),eq(0),eq(5));verify(api,never()).executeTransfer(any(),any(),any());verify(api,never()).preview(any(),any());
    }
}
