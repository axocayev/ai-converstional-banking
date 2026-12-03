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
    private BankingAgentState run(BankingApiClient api,Integer limit,String permission){
        var factory=new BankingToolsFactory(api,new ToolAuthorizationPolicy(false));var context=factory.resolve(user(permission),"history-test");
        var id=new BankingAgentState.Identity(UUID.randomUUID(),"alice",context.customerId());
        var draft=new TransferAgent.Context("old-source","old-destination","","",TransferAgent.Awaiting.AMOUNT,"az");
        return GraphRoutingTest.graph(m->"{\"intents\":[\"TRANSFER_HISTORY\"],\"language\":\"az\"}",(i,m)->"{\"kind\":\"OWN\",\"limit\":"+limit+"}").run(id,"sonuncu transferləri göstər","Previous topics: [TRANSFER]","history-test",factory.reads(context),AccountAgent.Context.empty(),draft,
                state->{throw new AssertionError("History must never invoke preparation");});
    }
    @Test void realGraphReadsHistoryWithoutPreparingOrExecutingAndPausesTheOldAmountQuestion(){
        var api=api();when(api.transfers(any(),eq(5))).thenReturn(List.of(new TransferHistoryItem(UUID.randomUUID(),"**** 1234","**** 5678",new BigDecimal("77.00"),"AZN","COMPLETED","MBT-known",Instant.parse("2026-11-08T12:00:00Z"))));
        var result=run(api,null,"transfers:create");
        assertEquals("OK",result.toolResults().getFirst().status());assertTrue(result.<String>value("response").orElseThrow().contains("77.00 AZN"));assertNull(result.transferAction());
        assertEquals(TransferAgent.Awaiting.NONE,result.transferContext().awaiting());assertEquals("old-source",result.transferContext().source());
        verify(api).transfers(any(),eq(5));verify(api,never()).balances(any());verify(api,never()).executeTransfer(any(),any(),any());verify(api,never()).transfer(any(),any(),any());
    }
    @Test void permissionDenialAndInvalidLimitsNeverCallTheBank(){
        var api=api();assertEquals("TOOL_AUTHORIZATION_DENIED",run(api,5,"accounts:read").error());
        for(int limit:new int[]{0,-5,21})assertEquals("INVALID",run(api,limit,"transfers:create").toolResults().getFirst().status());
        verify(api,never()).transfers(any(),anyInt());verify(api,never()).executeTransfer(any(),any(),any());
    }
}
