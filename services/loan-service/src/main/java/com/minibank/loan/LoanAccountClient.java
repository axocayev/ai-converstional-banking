package com.minibank.loan;

import java.util.*;
import java.math.BigDecimal;
import java.time.Instant;
public interface LoanAccountClient {
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record Eligibility(UUID accountId,UUID customerId,String currency,String status) {}
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record Entry(UUID accountId,String direction,BigDecimal amount,String currency) {}
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record Operation(UUID operationId,UUID referenceId,String type,String status,Instant createdAt,List<Entry> entries) {}
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record Outcome(UUID operationId,UUID applicationId,String status,Integer errorStatus,String errorCode,String errorMessage,Operation operation) {}
    Eligibility eligibility(UUID accountId);
    Optional<Outcome> outcome(UUID operationId);
    void post(DisbursementWork work);
}
