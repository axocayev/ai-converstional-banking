package com.minibank.ai.tools;
import java.math.*;
import java.util.*;
import dev.langchain4j.agent.tool.Tool;
import com.minibank.ai.BankingContracts.*;
public final class LoanTools {
 private final CustomerContext context;private final BankingApiClient api;private final ToolAuthorizationPolicy policy;
 public LoanTools(CustomerContext context,BankingApiClient api,ToolAuthorizationPolicy policy){this.context=context;this.api=api;this.policy=policy;}
 @Tool("List active loan products from the bank catalog")
 public Result<List<LoanProduct>> getLoanProducts(){return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.LOANS,()->api.loanProducts(context));}
 @Tool("Read the authenticated customer's loan principal, balance, rate and status. Page size 1–20")
 public Result<Loans> getMyLoans(int page,int size){return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.LOANS,()->{ToolCalls.page(page,size);return api.loans(context,page,size);});}
 public Result<Loans> loanDetails(int page,int size){return getMyLoans(page,size);}
 @Tool("Read one loan belonging to the authenticated customer")
 public Result<Loan> getLoanDetails(UUID loanId){return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.LOANS,()->api.loan(context,Objects.requireNonNull(loanId)));}
 @Tool("Calculate an illustrative installment from the current bank product rate and terms")
 public Result<LoanEstimate> calculateLoan(UUID productId,BigDecimal amount,int termMonths){return ToolCalls.run(context,policy,ToolAuthorizationPolicy.Method.LOANS,()->{
  Objects.requireNonNull(productId);ToolCalls.amount(amount);
  var product=api.loanProducts(context).stream().filter(p->productId.equals(p.id())&&p.active()).findFirst().orElseThrow(()->new BankingCallException(Status.NOT_FOUND,"PRODUCT_NOT_FOUND"));
  if(amount.compareTo(product.minAmount())<0||amount.compareTo(product.maxAmount())>0||termMonths<product.minTermMonths()||termMonths>product.maxTermMonths()||termMonths<1||termMonths>360||!"AZN".equals(product.currency()))throw new IllegalArgumentException("Invalid product terms");
  var rate=product.annualInterestRate();if(rate==null||rate.signum()<0||rate.compareTo(new BigDecimal("100"))>0||rate.scale()>4)throw new BankingCallException(Status.UNAVAILABLE,"INVALID_PRODUCT_RATE");
  BigDecimal payment;if(rate.signum()==0)payment=amount.divide(BigDecimal.valueOf(termMonths),2,RoundingMode.HALF_UP);else{var mc=MathContext.DECIMAL128;var monthly=rate.divide(new BigDecimal("1200"),mc);var factor=BigDecimal.ONE.add(monthly,mc).pow(termMonths,mc);payment=amount.multiply(monthly,mc).multiply(factor,mc).divide(factor.subtract(BigDecimal.ONE,mc),mc).setScale(2,RoundingMode.HALF_UP);}
  if(payment.precision()-payment.scale()>17)throw new IllegalArgumentException("Installment too large");return new LoanEstimate(productId,amount,termMonths,rate,payment);
 });}
}
