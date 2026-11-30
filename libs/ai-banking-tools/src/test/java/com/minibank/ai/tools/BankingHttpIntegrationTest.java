package com.minibank.ai.tools;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;
import com.minibank.ai.BankingContracts.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
class BankingHttpIntegrationTest {
 HttpServer server;String base;AtomicInteger tokens=new AtomicInteger(),accounts=new AtomicInteger(),mutations=new AtomicInteger(),historyReads=new AtomicInteger();AtomicReference<String> authorization=new AtomicReference<>(),delegation=new AtomicReference<>(),correlation=new AtomicReference<>(),key=new AtomicReference<>();AtomicInteger accountStatus=new AtomicInteger(200);AtomicReference<String> location=new AtomicReference<>();
 @BeforeEach void start() throws Exception {
  server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);base="http://127.0.0.1:"+server.getAddress().getPort();
  server.createContext("/token",e->{tokens.incrementAndGet();e.getRequestBody().readAllBytes();byte[] body="{\"access_token\":\"service-credential\",\"token_type\":\"Bearer\",\"expires_in\":300}".getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,body.length);e.getResponseBody().write(body);e.close();});
  server.createContext("/api/v1/me",e->{capture(e);respond(e,200,"{\"subject\":\"alice\",\"customerId\":\"10000000-0000-4000-8000-000000000001\",\"username\":\"private-name\",\"permissions\":[]}");});
  server.createContext("/api/v1/accounts",e->{capture(e);int count=accounts.incrementAndGet();int status=accountStatus.get();if(status==302){e.getResponseHeaders().set("Location",base+"/exfiltrate");respond(e,302,"");}else if(status==503&&count==1)respond(e,503,"{}");else if(status==403)respond(e,403,"{\"message\":\"private error details\"}");else respond(e,200,"[{\"id\":\"20000000-0000-4000-8000-000000000001\",\"balance\":\"10.00\",\"currency\":\"AZN\",\"status\":\"ACTIVE\",\"accountNumber\":\"PRIVATE-ACCOUNT-NUMBER\",\"customerId\":\"PRIVATE-CUSTOMER\"}]");});
  server.createContext("/api/v1/deposits/products",e->{capture(e);respond(e,200,"[{\"id\":\"30000000-0000-4000-8000-000000000001\",\"name\":\"Standard Deposit\",\"annualInterestRate\":\"8.25\",\"minAmount\":\"100.00\",\"termMonths\":12,\"active\":true}]");});
  server.createContext("/api/v1/transfers",e->{capture(e);
   if(e.getRequestMethod().equals("GET")){
    historyReads.incrementAndGet();respond(e,200,"[{\"id\":\"40000000-0000-4000-8000-000000000001\",\"sourceAccountId\":\"20000000-0000-4000-8000-000000001234\",\"destinationAccountId\":\"20000000-0000-4000-8000-000000005678\",\"amount\":\"77.00\",\"currency\":\"AZN\",\"status\":\"COMPLETED\",\"reference\":\"MBT-authoritative\",\"createdAt\":\"2026-11-08T12:00:00Z\",\"ownerSubject\":\"PRIVATE-OWNER\"}]");return;
   }
   mutations.incrementAndGet();key.set(e.getRequestHeaders().getFirst("Idempotency-Key"));e.getRequestBody().readAllBytes();respond(e,503,"{}");});
  server.createContext("/exfiltrate",e->{location.set("followed");respond(e,200,"[]");});server.start();
 }
 void capture(com.sun.net.httpserver.HttpExchange e){authorization.set(e.getRequestHeaders().getFirst("Authorization"));delegation.set(e.getRequestHeaders().getFirst("X-Customer-Authorization"));correlation.set(e.getRequestHeaders().getFirst("X-Correlation-ID"));}
 static void respond(com.sun.net.httpserver.HttpExchange e,int status,String text)throws java.io.IOException{byte[] data=text.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(status,data.length);e.getResponseBody().write(data);e.close();}
 @AfterEach void stop(){server.stop(0);}
 RestBankingApiClient client(){var credentials=new ServiceTokens("ai-orchestrator-service","test-only-secret",base+"/token");return new RestBankingApiClient(Map.of("customer-service",base,"account-service",base,"transfer-service",base,"loan-service",base,"deposit-service",base),credentials::token,1,1);}
 @Test void usesServiceCredentialPlusDelegatedJwtAndReturnsMinimalProjection(){var client=client();var context=new CustomerContextResolver(client).resolve(ToolPolicyTest.user("accounts:read"),"trace-http");var result=new AccountTools(context,client,new ToolAuthorizationPolicy(false)).accountBalances();assertEquals(Status.OK,result.status());assertEquals("Bearer service-credential",authorization.get());assertEquals("Bearer customer-credential",delegation.get());assertEquals("trace-http",correlation.get());String json=new tools.jackson.databind.ObjectMapper().writeValueAsString(result);assertFalse(json.contains("PRIVATE"));assertFalse(json.contains("accountNumber"));client.balances(context);assertEquals(2,tokens.get());}
 @Test void retriesSafeReadOnceButNeverAuthorizationDenial(){var client=client();var context=new CustomerContextResolver(client).resolve(ToolPolicyTest.user("accounts:read"),"trace-http");accountStatus.set(503);assertEquals(1,client.balances(context).size());assertEquals(2,accounts.get());accountStatus.set(403);var denial=new AccountTools(context,client,new ToolAuthorizationPolicy(false)).accountBalances();assertEquals(Status.DENIED,denial.status());assertEquals(3,accounts.get());assertFalse(denial.toString().contains("private"));}
 @Test void mutationFailureIsUncertainAndNeverAutomaticallyRetried(){var client=client();var context=new CustomerContextResolver(client).resolve(ToolPolicyTest.user("transfers:create"),"trace-http");var input=new TransferInput(UUID.randomUUID(),UUID.randomUUID(),new java.math.BigDecimal("1.00"),"AZN");var result=new FinancialOperationTools(context,client,new ToolAuthorizationPolicy(true)).createTransfer(input,"stable-operation");assertEquals(Status.UNCERTAIN,result.status());assertEquals(1,mutations.get());assertEquals("stable-operation",key.get());}
 @Test void retrievesTrustedDepositCatalogWithDelegation(){var client=client();var context=new CustomerContextResolver(client).resolve(ToolPolicyTest.user("deposits:open"),"trace-http");var result=new DepositTools(context,client,new ToolAuthorizationPolicy(false)).getDepositProducts();assertEquals(Status.OK,result.status());assertEquals("Standard Deposit",result.data().getFirst().name());assertEquals(new java.math.BigDecimal("8.25"),result.data().getFirst().annualInterestRate());assertEquals("Bearer customer-credential",delegation.get());}
 @Test void redirectsCannotExfiltrateCredentials(){var client=client();var context=new CustomerContextResolver(client).resolve(ToolPolicyTest.user("accounts:read"),"trace-http");accountStatus.set(302);assertThrows(BankingCallException.class,()->client.balances(context));assertNull(location.get());}
 @Test void readsOwnedTransferHistoryWithDelegationAndMasksAccountIdentifiers(){
  var client=client();var context=new CustomerContextResolver(client).resolve(ToolPolicyTest.user("transfers:create"),"trace-history");
  var result=new TransferTools(context,client,new ToolAuthorizationPolicy(false)).getRecentTransfers(5);
  assertEquals(Status.OK,result.status());assertEquals("77.00",result.data().getFirst().amount().toPlainString());
  assertEquals("**** 5678",result.data().getFirst().maskedDestinationAccountId());assertEquals("MBT-authoritative",result.data().getFirst().reference());
  assertEquals("Bearer customer-credential",delegation.get());assertEquals("trace-history",correlation.get());assertEquals(1,historyReads.get());assertEquals(0,mutations.get());
  String json=new tools.jackson.databind.ObjectMapper().writeValueAsString(result);assertFalse(json.contains("PRIVATE-OWNER"));assertFalse(json.contains("20000000-0000-4000-8000-000000005678"));
  assertEquals(Status.INVALID,new TransferTools(context,client,new ToolAuthorizationPolicy(false)).getRecentTransfers(21).status());assertEquals(1,historyReads.get());
 }
}
