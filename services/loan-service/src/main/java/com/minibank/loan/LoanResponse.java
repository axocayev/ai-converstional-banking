package com.minibank.loan;

import java.util.UUID;
import java.time.Instant;
import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonFormat;
public record LoanResponse(UUID id,UUID applicationId,UUID customerId,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal principal,
 @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal annualInterestRate,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal remainingPrincipal,LoanStatus status,Instant createdAt,String currency) {
 static LoanResponse from(Loan l) { return new LoanResponse(l.getId(),l.getApplicationId(),l.getCustomerId(),l.getPrincipal(),l.getAnnualInterestRate(),l.getRemainingPrincipal(),l.getStatus(),l.getCreatedAt(),"AZN"); }
}
