package com.minibank.account;
import java.util.UUID;
import java.math.BigDecimal;
import java.time.Instant;
public record LiabilityCreditResponse(UUID liabilityId,UUID applicationId,UUID customerId,UUID sourceAccountId,UUID operationId,String direction,@com.fasterxml.jackson.annotation.JsonFormat(shape=com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) BigDecimal amount,String currency,Instant bookingTime) {}
