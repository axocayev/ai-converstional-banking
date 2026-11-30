package com.minibank.account;
import java.util.UUID;
public record DepositFundingOutcome(UUID operationId,UUID applicationId,String status,Integer errorStatus,String errorCode,String errorMessage,OperationResponse operation,LiabilityCreditResponse liabilityCredit) {}
