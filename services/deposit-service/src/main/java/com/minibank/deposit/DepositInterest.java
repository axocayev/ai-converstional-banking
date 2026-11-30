package com.minibank.deposit;
import java.math.*;
public final class DepositInterest {
 private DepositInterest() {}
 public static BigDecimal maturity(BigDecimal principal,BigDecimal annualPercent,int months) {
  if(principal==null || principal.signum()<=0 || principal.scale()>2 || principal.precision()-principal.scale()>17 || annualPercent==null || annualPercent.signum()<0 || months<1 || months>120)
   throw new DepositProblem(400,"INVALID_DEPOSIT_TERMS","Invalid deposit amount or term");
  var interest=principal.multiply(annualPercent).multiply(BigDecimal.valueOf(months)).divide(BigDecimal.valueOf(1200),2,RoundingMode.HALF_UP);
  var result=principal.add(interest).setScale(2,RoundingMode.UNNECESSARY);
  if(result.precision()-result.scale()>17) throw new DepositProblem(400,"MATURITY_BALANCE_LIMIT","Expected maturity balance exceeds supported precision");
  return result;
 }
}
