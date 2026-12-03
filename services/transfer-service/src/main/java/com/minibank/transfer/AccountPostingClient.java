package com.minibank.transfer;

import java.util.*;
import java.math.BigDecimal;
import java.time.Instant;
public interface AccountPostingClient {
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record Entry(UUID accountId,String direction,BigDecimal amount,String currency) {}
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record Operation(UUID operationId,UUID referenceId,String type,String status,Instant createdAt,List<Entry> entries) {}
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    record Outcome(UUID operationId,UUID transferId,String status,Integer errorStatus,String errorCode,String errorMessage,Operation operation) {}
    Optional<Outcome> outcome(UUID operationId);
    void post(TransferWork work,String customerAccessToken);
    /** Asks the ledger to refuse this operation permanently unless it was already authorized. */
    void expire(TransferWork work);
}
