package com.minibank.loan;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="loans") @org.hibernate.annotations.Immutable
public class Loan {
    @Id private UUID id;
    @Column(nullable=false,updatable=false,unique=true) private UUID applicationId;
    @Column(nullable=false,updatable=false) private String ownerSubject;
    @Column(nullable=false,updatable=false) private UUID customerId;
    @Column(nullable=false,updatable=false,precision=19,scale=2) private BigDecimal principal;
    @Column(nullable=false,updatable=false,precision=9,scale=4) private BigDecimal annualInterestRate;
    @Column(nullable=false,updatable=false,precision=19,scale=2) private BigDecimal remainingPrincipal;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private LoanStatus status;
    @Column(nullable=false,updatable=false) private Instant createdAt;
    protected Loan() {}
    Loan(LoanApplication application,Instant bookedAt) { id=UUID.randomUUID();applicationId=application.getId();ownerSubject=application.getOwnerSubject();customerId=application.getCustomerId();principal=application.getAmount();annualInterestRate=application.getAnnualInterestRate();remainingPrincipal=principal;status=LoanStatus.ACTIVE;createdAt=bookedAt; }
    public UUID getId() { return id; } public UUID getApplicationId() { return applicationId; }
    public UUID getCustomerId() { return customerId; } public BigDecimal getPrincipal() { return principal; }
    public BigDecimal getAnnualInterestRate() { return annualInterestRate; } public BigDecimal getRemainingPrincipal() { return remainingPrincipal; }
    public LoanStatus getStatus() { return status; } public Instant getCreatedAt() { return createdAt; }
}
