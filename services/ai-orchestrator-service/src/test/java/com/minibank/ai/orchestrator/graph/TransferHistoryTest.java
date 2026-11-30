package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.time.Instant;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.tools.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class TransferHistoryTest {
    @Test void reportedAzerbaijaniPromptRoutesToHistoryWithoutModelClassification(){
        var router=new IntentRouter(message->{fail("Explicit transfer history should not need classification");return "";},1);
        for(String message:List.of("sonuncu 5 transferi göstər","son 5 köçürməni göstər","sonuncu 5 transferi goster","show my last 5 transfers")){
            assertEquals(List.of(Intent.TRANSFER),router.route(message));assertEquals(5,TransferHistoryQuery.limit(message));assertTrue(TransferHistoryQuery.requested(message));
        }
        assertFalse(TransferHistoryQuery.requested("I want to transfer"));assertFalse(TransferHistoryQuery.requested("account-1 hesabımdan 5 AZN hesaba köçür"));
    }
    @Test void countsAreBoundedAndAmbiguityIsRejected(){
        assertEquals(5,TransferHistoryQuery.limit("show recent transfers"));assertEquals(3,TransferHistoryQuery.limit("show 3 transfers"));
        for(String message:List.of("last 0 transfers","last -5 transfers","last 21 transfers","last 5.5 transfers","last 99999999999999999 transfers","last 3 transfers and last 5 transfers"))
            assertThrows(IllegalArgumentException.class,()->TransferHistoryQuery.limit(message));
    }
    @Test void formatterUsesNewestAuthoritativeRowsAndDoesNotExposeAccountIdentifiers(){
        List<TransferHistoryItem> rows=new ArrayList<>();
        for(int i=1;i<=7;i++)rows.add(new TransferHistoryItem(new UUID(0,i),"**** 1234","unmasked-destination",new BigDecimal(i+".25"),"AZN",i==7?"PENDING":"COMPLETED","MBT-"+i,Instant.parse("2026-11-08T12:00:00Z").plusSeconds(i)));
        String response=TransferHistoryDisplay.format(new Result<>(Status.OK,"OK",rows),5,true);
        assertTrue(response.startsWith("Son 5 köçürməniz"));assertTrue(response.indexOf("7.25 AZN")<response.indexOf("6.25 AZN"));
        assertTrue(response.contains("PENDING"));assertTrue(response.contains("MBT-3"));assertFalse(response.contains("MBT-2"));assertFalse(response.contains("unmasked-destination"));
    }
    @Test void emptyAndUnavailableHistoryNeverInventsTransfers(){
        assertTrue(TransferHistoryDisplay.format(new Result<>(Status.OK,"OK",List.of()),5,true).contains("Hələ köçürməniz yoxdur"));
        assertTrue(TransferHistoryDisplay.format(new Result<>(Status.UNAVAILABLE,"UNAVAILABLE",null),5,true).contains("əlçatan deyil"));
    }
    private BankingApiClient api(){
        var api=mock(BankingApiClient.class);
        when(api.identity(any(),any())).thenReturn(new BankingApiClient.Identity("alice",UUID.fromString("11111111-1111-4111-8111-111111111111")));
        return api;
    }
    private org.springframework.security.oauth2.jwt.Jwt user(String permission){
        return org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-only-token").header("alg","RS256").subject("alice")
                .claim("realm_access",Map.of("roles",List.of("CUSTOMER"))).claim("resource_access",Map.of("minibank-api",Map.of("roles",List.of(permission)))).claim("scope",permission).build();
    }
    private BankingAgentState run(BankingApiClient api,String message,String permission){
        var factory=new BankingToolsFactory(api,new ToolAuthorizationPolicy(false));var context=factory.resolve(user(permission),"history-test");
        var id=new BankingAgentState.Identity(UUID.randomUUID(),"alice",context.customerId());
        var draft=new TransferAgent.Context("old-source","old-destination","","",TransferAgent.Awaiting.AMOUNT,"az");
        return GraphRoutingTest.graph(m->"{\"intents\":[\"UNSUPPORTED\"]}").run(id,message,"Previous topics: [TRANSFER]","history-test",factory.reads(context),AccountAgent.Context.empty(),draft,
                state->{throw new AssertionError("History must never invoke preparation");});
    }
    @Test void realGraphReadsHistoryWithoutPreparingOrExecutingAndPausesTheOldAmountQuestion(){
        var api=api();when(api.transfers(any(),eq(5))).thenReturn(List.of(new TransferHistoryItem(UUID.randomUUID(),"**** 1234","**** 5678",new BigDecimal("77.00"),"AZN","COMPLETED","MBT-known",Instant.parse("2026-11-08T12:00:00Z"))));
        var result=run(api,"sonuncu 5 transferi göstər","transfers:create");
        assertEquals("OK",result.toolResults().getFirst().status());assertTrue(result.<String>value("response").orElseThrow().contains("77.00 AZN"));assertNull(result.transferAction());
        assertEquals(TransferAgent.Awaiting.NONE,result.transferContext().awaiting());assertEquals("old-source",result.transferContext().source());
        verify(api).transfers(any(),eq(5));verify(api,never()).balances(any());verify(api,never()).executeTransfer(any(),any(),any());verify(api,never()).transfer(any(),any(),any());
    }
    @Test void permissionDenialAndInvalidLimitsNeverCallTheBank(){
        var api=api();assertEquals("TOOL_AUTHORIZATION_DENIED",run(api,"sonuncu 5 transferi göstər","accounts:read").error());
        assertEquals("INVALID",run(api,"sonuncu 21 transferi göstər","transfers:create").toolResults().getFirst().status());
        verify(api,never()).transfers(any(),anyInt());verify(api,never()).executeTransfer(any(),any(),any());
    }
}
