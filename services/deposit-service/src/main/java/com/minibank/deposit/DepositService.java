package com.minibank.deposit;
import java.math.*;
import java.util.*;
import com.minibank.deposit.DepositModels.*;
import com.minibank.foundation.CustomerAccess;
import com.minibank.security.StaffScope;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
@Service
public class DepositService {
 private final DepositStore store;private final DepositFunding funding;private final DepositAccountClient accounts;private final CustomerAccess customers;
 public DepositService(DepositStore store,DepositFunding funding,DepositAccountClient accounts,CustomerAccess customers){this.store=store;this.funding=funding;this.accounts=accounts;this.customers=customers;}
 public List<Product> products(Jwt jwt){customers.requireCustomer(jwt);return store.products();}
 public Application create(Jwt jwt,Request request,String key){
  UUID customer=customers.requireCustomer(jwt);
  if(key==null||!key.matches("[A-Za-z0-9._:-]{1,128}"))throw new DepositProblem(400,"INVALID_IDEMPOTENCY_KEY","A valid Idempotency-Key is required");
  var previous=store.findByKey(jwt.getSubject(),key);
  if(previous.isPresent()) {
   var a=previous.get();
   if(!a.customerId().equals(customer)||!a.productId().equals(request.productId())||!a.sourceAccountId().equals(request.sourceAccountId())||a.amount().compareTo(request.amount())!=0||a.termMonths()!=request.termMonths())
    throw new DepositProblem(409,"IDEMPOTENCY_CONFLICT","Key already used for different deposit terms");
   return "REQUESTED".equals(a.status())?funding.advance(a.id(),"Bearer "+jwt.getTokenValue()):a;
  }
  var product=store.product(request.productId());if(request.termMonths()!=product.termMonths())throw new DepositProblem(400,"INVALID_TERM","Term must equal the selected product term");
  if(request.amount().compareTo(product.minAmount())<0)throw new DepositProblem(400,"AMOUNT_BELOW_MINIMUM","Deposit amount is below product minimum");
  DepositInterest.maturity(request.amount(),product.annualInterestRate(),product.termMonths());
  // A replay must reuse its durable application even when the source balance has since changed.
  if(previous.isEmpty()){
   var source=accounts.eligibility(request.sourceAccountId());
   if(!customer.equals(source.customerId()))throw new DepositProblem(404,"ACCOUNT_NOT_FOUND","Account not found");
   if(!"ACTIVE".equals(source.status()))throw new DepositProblem(409,"ACCOUNT_INACTIVE","Source account is not active");
   if(!"AZN".equals(source.currency()))throw new DepositProblem(400,"UNSUPPORTED_CURRENCY","Only AZN is supported");
   if(source.availableBalance().compareTo(request.amount())<0)throw new DepositProblem(409,"INSUFFICIENT_FUNDS","Insufficient available balance");
  }
  var a=store.create(jwt.getSubject(),customer,request,key,product);
  if("REQUESTED".equals(a.status()))return funding.advance(a.id(),"Bearer "+jwt.getTokenValue());
  return a;
 }
 @PreAuthorize("(hasRole('BANK_OPERATOR') or hasRole('ADMIN')) and hasAuthority('PERM_applications:review') and hasAuthority('SCOPE_applications:review')")
 public List<Application> staff(UUID customerId,int page,int size,Jwt jwt){StaffScope.require(jwt,customerId);if(page<0||size<1||size>50)throw new DepositProblem(400,"INVALID_PAGE","Invalid page");return store.applications(customerId,size,page*size);}
 public List<Application> applications(Jwt jwt,int page,int size){return store.applications(customers.requireCustomer(jwt),size,page*size);}
 public Application application(Jwt jwt,UUID id){return store.application(id,customers.requireCustomer(jwt));}
 public List<Account> deposits(Jwt jwt,int page,int size){return store.accounts(customers.requireCustomer(jwt),size,page*size);}
 public Account deposit(Jwt jwt,UUID id){return store.account(id,customers.requireCustomer(jwt));}
}
