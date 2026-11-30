package com.minibank.deposit;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

public final class DepositModels {
 private DepositModels() {}
 public record Product(UUID id,String name,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal annualInterestRate,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal minAmount,int termMonths,boolean active) {}
 public record Request(@NotNull UUID productId,@NotNull UUID sourceAccountId,@NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount,@NotNull @Min(1) @Max(120) Integer termMonths) {}
 public record Application(UUID id,UUID customerId,UUID sourceAccountId,UUID productId,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal amount,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal annualInterestRate,int termMonths,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal expectedMaturityBalance,String status,UUID operationId,UUID liabilityId,UUID depositAccountId,Instant createdAt,Instant fundedAt,String errorCode) {}
 public record Account(UUID id,UUID applicationId,UUID customerId,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal principal,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal annualInterestRate,LocalDate openingDate,LocalDate maturityDate,@JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal expectedMaturityBalance,String status) {}
 @JsonIgnoreProperties(ignoreUnknown=true) public record Eligibility(UUID accountId,UUID customerId,String currency,String status,BigDecimal availableBalance) {}
 @JsonIgnoreProperties(ignoreUnknown=true) public record Entry(UUID accountId,String direction,BigDecimal amount,String currency) {}
 @JsonIgnoreProperties(ignoreUnknown=true) public record Operation(UUID operationId,UUID referenceId,String type,String status,Instant createdAt,List<Entry> entries) {}
 @JsonIgnoreProperties(ignoreUnknown=true) public record Liability(UUID liabilityId,UUID applicationId,UUID customerId,UUID sourceAccountId,UUID operationId,String direction,BigDecimal amount,String currency,Instant bookingTime) {}
 @JsonIgnoreProperties(ignoreUnknown=true) public record Outcome(UUID operationId,UUID applicationId,String status,Integer errorStatus,String errorCode,String errorMessage,Operation operation,Liability liabilityCredit) {}
}
