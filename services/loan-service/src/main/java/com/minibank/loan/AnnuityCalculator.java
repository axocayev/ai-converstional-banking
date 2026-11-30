package com.minibank.loan;

import java.math.*;
public final class AnnuityCalculator {
    private static final MathContext MC=MathContext.DECIMAL128;
    private static final BigDecimal MAX=new BigDecimal("99999999999999999.99");
    public static BigDecimal payment(BigDecimal principal,BigDecimal annualPercentage,int months) {
        if(principal==null || principal.signum()<=0 || principal.scale()>2 || principal.compareTo(MAX)>0
                || annualPercentage==null || annualPercentage.signum()<0 || annualPercentage.scale()>4 || annualPercentage.compareTo(new BigDecimal("100"))>0 || months<1 || months>360)
            throw new LoanProblem(400,"INVALID_LOAN_TERMS","Invalid principal, annual percentage or term");
        if(annualPercentage.signum()==0) return principal.divide(BigDecimal.valueOf(months),2,RoundingMode.HALF_UP);
        BigDecimal rate=annualPercentage.divide(new BigDecimal("1200"),MC);
        BigDecimal factor=BigDecimal.ONE.add(rate,MC).pow(months,MC);
        var result=principal.multiply(rate,MC).multiply(factor,MC).divide(factor.subtract(BigDecimal.ONE,MC),MC).setScale(2,RoundingMode.HALF_UP);
        if(result.compareTo(MAX)>0) throw new LoanProblem(422,"INSTALLMENT_LIMIT_EXCEEDED","Estimated installment exceeds supported money precision");
        return result;
    }
    private AnnuityCalculator() {}
}
