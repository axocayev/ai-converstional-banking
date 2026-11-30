package com.minibank.loan;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="loan_decision_audit") @org.hibernate.annotations.Immutable
public class LoanDecisionAudit {
    @Id private UUID id;
    @Column(nullable=false,updatable=false) private UUID applicationId;
    @Column(nullable=false,updatable=false,length=30) private String action;
    @Column(nullable=false,updatable=false) private String actorSubject;
    @Column(updatable=false,length=250) private String reason;
    @Column(nullable=false,updatable=false) private Instant createdAt;
    protected LoanDecisionAudit() {}
    LoanDecisionAudit(UUID application,String action,String actor,String reason) { id=UUID.randomUUID();applicationId=application;this.action=action;actorSubject=actor;this.reason=reason;createdAt=Instant.now(); }
    public UUID getId() { return id; } public UUID getApplicationId() { return applicationId; } public String getAction() { return action; }
    public String getActorSubject() { return actorSubject; } public String getReason() { return reason; } public Instant getCreatedAt() { return createdAt; }
}
