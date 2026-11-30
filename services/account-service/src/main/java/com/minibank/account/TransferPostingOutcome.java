package com.minibank.account;

import java.util.UUID;
public record TransferPostingOutcome(UUID operationId, UUID transferId, String status, Integer errorStatus,
        String errorCode, String errorMessage, OperationResponse operation) {}
