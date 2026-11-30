package com.minibank.ai.tools;
import java.util.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.function.Supplier;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.minibank.ai.BankingContracts.*;
import org.springframework.web.client.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.security.oauth2.jwt.Jwt;
/** Fixed endpoint templates and minimal projections. URLs are configuration, never model arguments. */
public final class RestBankingApiClient implements BankingApiClient {
 private final Map<String,RestClient> clients;private final java.util.function.Function<String,String> tokens;
 public RestBankingApiClient(Map<String,String> configuredUrls,java.util.function.Function<String,String> tokens,int connectSeconds,int readSeconds){
  if(connectSeconds<1||connectSeconds>30||readSeconds<1||readSeconds>30)throw new IllegalArgumentException("Invalid banking HTTP timeouts");
  this.tokens=tokens;Map<String,RestClient> map=new HashMap<>();
  for(String service:List.of("customer-service","account-service","transfer-service","loan-service","deposit-service")){
   String url=Objects.requireNonNull(configuredUrls.get(service));var uri=java.net.URI.create(url);if(!Set.of("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getQuery()!=null||uri.getFragment()!=null)throw new IllegalArgumentException("Invalid configured banking origin");
   var factory=new SimpleClientHttpRequestFactory(){@Override protected void prepareConnection(java.net.HttpURLConnection connection,String method)throws java.io.IOException{super.prepareConnection(connection,method);connection.setInstanceFollowRedirects(false);}};factory.setConnectTimeout(Duration.ofSeconds(connectSeconds));factory.setReadTimeout(Duration.ofSeconds(readSeconds));map.put(service,RestClient.builder().baseUrl(url).requestFactory(factory).build());
  }clients=Map.copyOf(map);
 }
 @JsonIgnoreProperties(ignoreUnknown=true) public record IdentityWire(String subject,UUID customerId) {}
 @JsonIgnoreProperties(ignoreUnknown=true) public record BalanceWire(UUID id,String currency,BigDecimal balance,String status,String accountNumber) {Balance projection(){return new Balance(id,currency,balance,status,accountNumber!=null&&accountNumber.length()>=4?"**** "+accountNumber.substring(accountNumber.length()-4):"****");}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record PageWire<T>(List<T> items,int page,int size,long totalElements) {}
 @JsonIgnoreProperties(ignoreUnknown=true) public record TransactionWire(String direction,BigDecimal amount,String currency,Instant bookingTime){Transaction projection(){return new Transaction(direction,amount,currency,bookingTime);}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record LoanProductWire(UUID id,String name,BigDecimal annualInterestRate,BigDecimal minAmount,BigDecimal maxAmount,int minTermMonths,int maxTermMonths,boolean active,String currency){LoanProduct projection(){return new LoanProduct(id,name,annualInterestRate,minAmount,maxAmount,minTermMonths,maxTermMonths,active,currency);}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record LoanWire(UUID id,BigDecimal principal,BigDecimal remainingPrincipal,BigDecimal annualInterestRate,String status){Loan projection(){return new Loan(id,principal,remainingPrincipal,annualInterestRate,status);}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record DepositProductWire(UUID id,String name,BigDecimal annualInterestRate,BigDecimal minAmount,int termMonths,boolean active){DepositProduct projection(){return new DepositProduct(id,name,annualInterestRate,minAmount,termMonths,active);}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record DepositWire(UUID id,BigDecimal principal,BigDecimal annualInterestRate,LocalDate maturityDate,BigDecimal expectedMaturityBalance,String status){Deposit projection(){return new Deposit(id,principal,annualInterestRate,maturityDate,expectedMaturityBalance,status);}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record OperationWire(UUID id,String status,String failureCode,String errorCode){Operation projection(){return new Operation(id,status,failureCode==null?errorCode:failureCode);}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record RecipientWire(UUID accountId,String maskedAccountNumber,String currency){Recipient projection(){return new Recipient(accountId,maskedAccountNumber,currency);}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record ReceiptWire(UUID id,UUID operationId,UUID sourceAccountId,UUID destinationAccountId,BigDecimal amount,String currency,String status,String reference,String failureCode,UUID customerId,String idempotencyKey){TransferReceipt projection(){return new TransferReceipt(id,operationId,sourceAccountId,destinationAccountId,amount,currency,status,reference,failureCode,customerId,idempotencyKey);}}
 @JsonIgnoreProperties(ignoreUnknown=true) public record TransferHistoryWire(UUID id,UUID sourceAccountId,UUID destinationAccountId,BigDecimal amount,String currency,String status,String reference,Instant createdAt){
  TransferHistoryItem projection(){return new TransferHistoryItem(id,maskId(sourceAccountId),maskId(destinationAccountId),amount,currency,status,reference,createdAt);}
 }
 private static String maskId(UUID id){return id==null?"****":"**** "+id.toString().substring(32);}
 @JsonIgnoreProperties(ignoreUnknown=true) public record PreviewWire(UUID sourceAccountId,UUID destinationAccountId,BigDecimal amount,String currency,boolean sufficientFunds,String status){TransferPreview projection(){return new TransferPreview(sourceAccountId,destinationAccountId,amount,currency,sufficientFunds,status);}}
 private RestClient.RequestHeadersSpec<?> read(String target,String scope,Jwt user,String trace,String path){return clients.get(target).get().uri(path).headers(h->{h.setBearerAuth(tokens.apply(scope));h.set("X-Customer-Authorization","Bearer "+user.getTokenValue());h.set("X-Correlation-ID",trace);});}
 private RestClient.RequestHeadersSpec<?> write(CustomerContext context,ToolAuthorizationPolicy.Method method,String path,Object body,String key){return clients.get(method.target).post().uri(path).headers(h->{h.setBearerAuth(tokens.apply(method.scope));h.set("X-Customer-Authorization","Bearer "+context.user().getTokenValue());h.set("X-Correlation-ID",context.correlationId());if(key!=null)h.set("Idempotency-Key",key);}).body(body);}
 private <T>T call(boolean safe,Supplier<T> request){for(int i=0;i<(safe?2:1);i++)try{T result=request.get();if(result==null)throw new BankingCallException(Status.UNAVAILABLE,"EMPTY_BANK_RESPONSE");return result;}
  catch(RestClientResponseException e){int status=e.getStatusCode().value();if(safe&&i==0&&status>=500)continue;Status mapped=status==401||status==403?Status.DENIED:status==404?Status.NOT_FOUND:status>=400&&status<500?Status.INVALID:safe?Status.UNAVAILABLE:Status.UNCERTAIN;throw new BankingCallException(mapped,status==401||status==403?"BANK_AUTHORIZATION_DENIED":status==404?"BANK_RESOURCE_NOT_FOUND":status<500?"BANK_REQUEST_REJECTED":"BANK_OUTCOME_UNCONFIRMED");}
  catch(ResourceAccessException e){if(safe&&i==0)continue;throw new BankingCallException(safe?Status.UNAVAILABLE:Status.UNCERTAIN,"BANK_CONNECTION_UNCONFIRMED");}
  catch(BankingCallException e){throw e;}catch(RuntimeException e){throw new BankingCallException(safe?Status.UNAVAILABLE:Status.UNCERTAIN,"BANK_CLIENT_UNAVAILABLE");}
  throw new BankingCallException(Status.UNAVAILABLE,"BANK_UNAVAILABLE");}
 public Identity identity(Jwt user,String trace){var wire=call(true,()->read("customer-service","ai:customer:context",user,trace,"/api/v1/me").retrieve().body(IdentityWire.class));return new Identity(wire.subject(),wire.customerId());}
 public List<Balance> balances(CustomerContext c){return call(true,()->read("account-service","ai:accounts:read",c.user(),c.correlationId(),"/api/v1/accounts").retrieve().body(new ParameterizedTypeReference<List<BalanceWire>>(){})).stream().limit(20).map(BalanceWire::projection).toList();}
 public Balance account(CustomerContext c,UUID id){return call(true,()->read("account-service","ai:accounts:read",c.user(),c.correlationId(),"/api/v1/accounts/"+id).retrieve().body(BalanceWire.class)).projection();}
 public Transactions transactions(CustomerContext c,UUID id,int page,int size){var p=call(true,()->read("account-service","ai:accounts:read",c.user(),c.correlationId(),"/api/v1/accounts/"+id+"/transactions?page="+page+"&size="+size).retrieve().body(new ParameterizedTypeReference<PageWire<TransactionWire>>(){}));return new Transactions(p.items().stream().limit(20).map(TransactionWire::projection).toList(),p.page(),p.size(),p.totalElements());}
 public List<LoanProduct> loanProducts(CustomerContext c){var p=call(true,()->read("loan-service","ai:loans:read",c.user(),c.correlationId(),"/api/v1/loans/products?page=0&size=20").retrieve().body(new ParameterizedTypeReference<PageWire<LoanProductWire>>(){}));return p.items().stream().filter(LoanProductWire::active).map(LoanProductWire::projection).toList();}
 public Loan loan(CustomerContext c,UUID id){return call(true,()->read("loan-service","ai:loans:read",c.user(),c.correlationId(),"/api/v1/loans/"+id).retrieve().body(LoanWire.class)).projection();}
 public Loans loans(CustomerContext c,int page,int size){var p=call(true,()->read("loan-service","ai:loans:read",c.user(),c.correlationId(),"/api/v1/loans?page="+page+"&size="+size).retrieve().body(new ParameterizedTypeReference<PageWire<LoanWire>>(){}));return new Loans(p.items().stream().limit(20).map(LoanWire::projection).toList(),p.page(),p.size(),p.totalElements());}
 public List<DepositProduct> depositProducts(CustomerContext c){return call(true,()->read("deposit-service","ai:deposits:read",c.user(),c.correlationId(),"/api/v1/deposits/products").retrieve().body(new ParameterizedTypeReference<List<DepositProductWire>>(){})).stream().filter(DepositProductWire::active).limit(20).map(DepositProductWire::projection).toList();}
 public Deposit deposit(CustomerContext c,UUID id){return call(true,()->read("deposit-service","ai:deposits:read",c.user(),c.correlationId(),"/api/v1/deposits/"+id).retrieve().body(DepositWire.class)).projection();}
 public List<Deposit> deposits(CustomerContext c,int page,int size){return call(true,()->read("deposit-service","ai:deposits:read",c.user(),c.correlationId(),"/api/v1/deposits?page="+page+"&size="+size).retrieve().body(new ParameterizedTypeReference<List<DepositWire>>(){})).stream().limit(20).map(DepositWire::projection).toList();}
 public List<TransferHistoryItem> transfers(CustomerContext c,int limit){
  if(limit<1||limit>20)throw new IllegalArgumentException("Transfer history limit must be 1–20");
  var rows=call(true,()->read("transfer-service","ai:transfers:create",c.user(),c.correlationId(),"/api/v1/transfers").retrieve().body(new ParameterizedTypeReference<List<TransferHistoryWire>>(){}));
  if(rows.stream().anyMatch(row->row.id()==null||row.createdAt()==null))throw new BankingCallException(Status.UNAVAILABLE,"INVALID_TRANSFER_HISTORY");
  return rows.stream().sorted(Comparator.comparing(TransferHistoryWire::createdAt).thenComparing(TransferHistoryWire::id).reversed()).limit(limit).map(TransferHistoryWire::projection).toList();
 }
 public TransferPreview preview(CustomerContext c,TransferInput input){return call(true,()->write(c,ToolAuthorizationPolicy.Method.TRANSFER_PREVIEW,"/api/v1/accounts/transfer-preview",input,null).retrieve().body(PreviewWire.class)).projection();}
 public Recipient resolveRecipient(CustomerContext c,String identifier){return call(true,()->write(c,ToolAuthorizationPolicy.Method.TRANSFER_PREVIEW,"/api/v1/accounts/transfer-preview/recipient",Map.of("identifier",identifier),null).retrieve().body(RecipientWire.class)).projection();}
 public TransferReceipt executeTransfer(CustomerContext c,TransferInput input,String key){
  // Error bodies are not receipts. A durable FAILED receipt is retrieved through the scoped read API.
  return call(false,()->write(c,ToolAuthorizationPolicy.Method.CREATE_TRANSFER,"/api/v1/transfers",input,key).retrieve().body(ReceiptWire.class)).projection();
 }
 public Optional<TransferReceipt> findTransfer(CustomerContext c,String key,UUID operationId){
  if(key==null||!key.matches("[A-Za-z0-9._:-]{1,128}"))throw new IllegalArgumentException("Invalid receipt key");
  String path=operationId==null?"/api/v1/transfers/by-idempotency-key?key="+key:"/api/v1/transfers/operations/"+operationId;
  try{return Optional.of(call(true,()->read("transfer-service","ai:transfers:create",c.user(),c.correlationId(),path).retrieve().body(ReceiptWire.class)).projection());}
  catch(BankingCallException e){if(e.status()==Status.NOT_FOUND)return Optional.empty();throw e;}
 }
 public Operation transfer(CustomerContext c,TransferInput input,String key){return call(false,()->write(c,ToolAuthorizationPolicy.Method.CREATE_TRANSFER,"/api/v1/transfers",input,key).retrieve().body(OperationWire.class)).projection();}
 public Operation applyLoan(CustomerContext c,LoanInput input,String key){return call(false,()->write(c,ToolAuthorizationPolicy.Method.APPLY_LOAN,"/api/v1/loans/applications",input,key).retrieve().body(OperationWire.class)).projection();}
 public Operation openDeposit(CustomerContext c,DepositInput input,String key){return call(false,()->write(c,ToolAuthorizationPolicy.Method.OPEN_DEPOSIT,"/api/v1/deposits/applications",input,key).retrieve().body(OperationWire.class)).projection();}
}
