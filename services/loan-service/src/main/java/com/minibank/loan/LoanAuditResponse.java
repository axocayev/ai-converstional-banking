package com.minibank.loan;

import java.util.UUID;
import java.time.Instant;
public record LoanAuditResponse(UUID id,String action,String actorSubject,String reason,Instant createdAt) {
 static LoanAuditResponse from(LoanDecisionAudit a) { return new LoanAuditResponse(a.getId(),a.getAction(),a.getActorSubject(),a.getReason(),a.getCreatedAt()); }
}
