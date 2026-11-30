package com.minibank.account;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Immutable
@Table(name = "account_operations")
public class AccountOperation {
    @Id private UUID id;
    @Column(nullable = false, unique = true, updatable = false, length = 128) private String idempotencyKey;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false, length = 24) private OperationType type;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false, length = 16) private OperationStatus status;
    @Column(nullable = false, updatable = false) private UUID referenceId;
    @Column(nullable = false, updatable = false, length = 64) private String requestHash;
    @Column(nullable = false, updatable = false, length = 64) private String caller;
    @Column(nullable = false, updatable = false, length = 255) private String actorSubject;
    @Column(updatable = false) private UUID sourceAccountId;
    @Column(updatable = false) private UUID destinationAccountId;
    @Column(nullable = false, updatable = false, precision = 19, scale = 2) private BigDecimal amount;
    @Column(nullable = false, updatable = false, length = 3) private String currency;
    @Column(nullable = false, updatable = false, length = 250) private String description;
    @Column(updatable = false, precision = 19, scale = 2) private BigDecimal sourceBalance;
    @Column(updatable = false, precision = 19, scale = 2) private BigDecimal destinationBalance;
    @Column(nullable = false, updatable = false) private Instant createdAt;
    protected AccountOperation() {}
    public UUID getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public OperationType getType() { return type; }
    public OperationStatus getStatus() { return status; }
    public UUID getReferenceId() { return referenceId; }
    public String getRequestHash() { return requestHash; }
    public String getCaller() { return caller; }
    public String getActorSubject() { return actorSubject; }
    public BigDecimal getSourceBalance() { return sourceBalance; }
    public BigDecimal getDestinationBalance() { return destinationBalance; }
    public Instant getCreatedAt() { return createdAt; }
}
