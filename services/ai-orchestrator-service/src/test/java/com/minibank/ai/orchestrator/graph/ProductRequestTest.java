package com.minibank.ai.orchestrator.graph;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.tools.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ProductRequestTest {
    BankingApiClient api;
    @BeforeEach void setup(){
        api=mock(BankingApiClient.class);
        when(api.identity(any(),any())).thenReturn(new BankingApiClient.Identity("alice",UUID.randomUUID()));
        when(api.loans(any(),anyInt(),anyInt())).thenReturn(new Loans(List.of(),0,10,0));
        when(api.loanProducts(any())).thenReturn(List.of(new LoanProduct(UUID.randomUUID(),"Personal Loan",new BigDecimal("12"),new BigDecimal("100"),new BigDecimal("100000"),6,60,true,"AZN")));
        when(api.depositProducts(any())).thenReturn(List.of(new DepositProduct(UUID.randomUUID(),"Saver",new BigDecimal("8"),new BigDecimal("100"),12,true)));
    }
    String ask(String intent,String kind,String language){
        var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test-only-token").header("alg","RS256").subject("alice").claim("realm_access",Map.of("roles",List.of("CUSTOMER")))
                .claim("resource_access",Map.of("minibank-api",Map.of("roles",List.of("loans:apply","deposits:open")))).claim("scope","loans:apply deposits:open").build();
        var factory=new BankingToolsFactory(api,new ToolAuthorizationPolicy(false));var context=factory.resolve(jwt,"product-test");
        return GraphRoutingTest.graph(m->"{\"intents\":[\""+intent+"\"],\"language\":\""+language+"\"}",(i,m)->"{\"kind\":\""+kind+"\",\"limit\":null}")
                .run(new BankingAgentState.Identity(UUID.randomUUID(),"alice",context.customerId()),"message","","product-test",factory.reads(context)).<String>value("response").orElseThrow();
    }
    @Test void wantingALoanShowsProductsAndWhereToApplyInsteadOfOwnLoans(){
        String answer=ask("LOAN","APPLY","en");
        assertTrue(answer.contains("Personal Loan: 12%"),answer);assertTrue(answer.contains("open Loans in the menu"),answer);assertFalse(answer.contains("You have no loans"));
        assertTrue(ask("LOAN","APPLY","az").contains("“Loans” səhifəsini açın"));
        // Only the catalogue is read: nothing is applied for.
        verify(api,times(2)).loanProducts(any());verify(api,atLeast(0)).identity(any(),any());verifyNoMoreInteractions(api);
    }
    @Test void otherLoanQuestionsAreUnchanged(){
        assertEquals("You have no loans.",ask("LOAN","OWN","en"));assertFalse(ask("LOAN","PRODUCTS","en").contains("To apply"));
        when(api.loanProducts(any())).thenReturn(List.of());assertEquals("No active loan products are available.",ask("LOAN","APPLY","en"));
    }
    @Test void openingADepositExplainsWhere(){assertTrue(ask("DEPOSIT","APPLY","en").contains("open Deposits in the menu"));}
}
