package com.minibank.loan;

import java.util.UUID;
import java.math.BigDecimal;
public record DisbursementWork(UUID applicationId,UUID operationId,UUID accountId,BigDecimal amount,String currency,String description,String postingKey,UUID leaseId) {}
