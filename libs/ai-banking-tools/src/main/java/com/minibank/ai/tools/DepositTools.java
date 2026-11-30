package com.minibank.ai.tools;
import java.util.*;
import java.math.*;
import dev.langchain4j.agent.tool.Tool;
import com.minibank.ai.BankingContracts.*;
public final class DepositTools {
 private final CustomerContext context;private final BankingApiClient api;private final ToolAuthorizationPolicy policy;
 public DepositTools(CustomerContext context,BankingApiClient api,ToolAuthorizationPolicy policy){this.context=context;this.api=api;this.policy=policy;}
 @Tool("Read active MiniBank deposit products, rates, minimum amounts and terms from deposit-service")
 public Result<List<DepositProduct>> getDepositProducts(){return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.DEPOSITS,()->api.depositProducts(context));}
 @Tool("Read the authenticated customer's deposit principal, rate, maturity and status. Page size 1–20")
 public Result<List<Deposit>> getMyDeposits(int page,int size){return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.DEPOSITS,()->{ToolCalls.page(page,size);return api.deposits(context,page,size);});}
 public Result<List<Deposit>> depositDetails(int page,int size){return getMyDeposits(page,size);}
 @Tool("Read one owned deposit with bank-verified ownership")
 public Result<Deposit> getDepositDetails(UUID depositId){return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.DEPOSITS,()->api.deposit(context,Objects.requireNonNull(depositId)));}
 @Tool("Calculate an illustrative simple-interest maturity balance using current bank product terms")
 public Result<DepositEstimate> calculateDeposit(UUID productId,BigDecimal principal,int termMonths){return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.DEPOSITS,()->{
  Objects.requireNonNull(productId);ToolCalls.amount(principal);
  var product=api.depositProducts(context).stream().filter(p->productId.equals(p.id())&&p.active()).findFirst().orElseThrow(()->new BankingCallException(Status.NOT_FOUND,"PRODUCT_NOT_FOUND"));
  if(termMonths!=product.termMonths()||termMonths<1||termMonths>120||principal.compareTo(product.minAmount())<0)throw new IllegalArgumentException("Invalid product terms");
  var rate=product.annualInterestRate();if(rate==null||rate.signum()<0||rate.compareTo(new BigDecimal("100"))>0)throw new BankingCallException(Status.UNAVAILABLE,"INVALID_PRODUCT_RATE");
  var interest=principal.multiply(rate).multiply(BigDecimal.valueOf(termMonths)).divide(BigDecimal.valueOf(1200),2,RoundingMode.HALF_UP);var maturity=principal.add(interest).setScale(2,RoundingMode.UNNECESSARY);if(maturity.precision()-maturity.scale()>17)throw new IllegalArgumentException("Maturity limit exceeded");return new DepositEstimate(productId,principal,rate,termMonths,maturity);
 });}
}
