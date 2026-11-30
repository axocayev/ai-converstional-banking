package com.minibank.loan;

import java.util.UUID;
import java.time.Instant;
import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonFormat;
public record LoanApplicationResponse(UUID id,UUID customerId,UUID productId,UUID disbursementAccountId,
 @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal amount,int termMonths,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal annualInterestRate,
 @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal monthlyPayment,ApplicationStatus status,Instant createdAt,Instant decidedAt,String decidedBy,String rejectionReason,
 DisbursementStatus disbursementStatus,String failureCode,Integer failureHttpStatus,UUID operationId,String currency) {
 static LoanApplicationResponse from(LoanApplication a) { return new LoanApplicationResponse(a.getId(),a.getCustomerId(),a.getProductId(),a.getDisbursementAccountId(),a.getAmount(),a.getTermMonths(),a.getAnnualInterestRate(),a.getMonthlyPayment(),a.getStatus(),a.getCreatedAt(),a.getDecidedAt(),a.getDecidedBy(),a.getRejectionReason(),a.getDisbursementStatus(),a.getFailureCode(),a.getFailureHttpStatus(),a.getOperationId(),"AZN"); }
}
