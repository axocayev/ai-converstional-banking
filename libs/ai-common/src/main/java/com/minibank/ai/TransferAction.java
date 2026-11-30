package com.minibank.ai;

import java.time.Instant;
import java.util.UUID;

/** Authoritative action projection; account identifiers and credentials never enter model output. */
public record TransferAction(UUID actionId,String source,String destination,String amount,String currency,
                             String reference,Instant expiresAt,String status,UUID transferId,UUID operationId,
                             String receiptReference,String failureCode) implements java.io.Serializable {}
