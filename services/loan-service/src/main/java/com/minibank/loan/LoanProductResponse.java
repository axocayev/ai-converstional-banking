package com.minibank.loan;

import java.util.UUID;
import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonFormat;
public record LoanProductResponse(UUID id,String name,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal annualInterestRate,
 @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal minAmount,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal maxAmount,int minTermMonths,int maxTermMonths,boolean active,String currency) {
 static LoanProductResponse from(LoanProduct p) { return new LoanProductResponse(p.getId(),p.getName(),p.getAnnualInterestRate(),p.getMinAmount(),p.getMaxAmount(),p.getMinTermMonths(),p.getMaxTermMonths(),p.isActive(),"AZN"); }
}
