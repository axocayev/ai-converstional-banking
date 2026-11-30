package com.minibank.account;

import jakarta.persistence.*;
import org.hibernate.annotations.Immutable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity @Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {
    @Id
    @Column(nullable = false, updatable = false) private UUID id;
    @Column(nullable = false, updatable = false) private UUID operationId;
    @Column(nullable = false, updatable = false) private UUID accountId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 8) private Direction direction;
    @Column(nullable = false, updatable = false, precision = 19, scale = 2) private BigDecimal amount;
    @Column(nullable = false, updatable = false, length = 3) private String currency;
    @Column(nullable = false, updatable = false) private Instant bookingTime;
    @Column(nullable = false, updatable = false, length = 250) private String description;
    protected LedgerEntry() {}
    public UUID getId() { return id; }
    public UUID getOperationId() { return operationId; }
    public UUID getAccountId() { return accountId; }
    public Direction getDirection() { return direction; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public Instant getBookingTime() { return bookingTime; }
    public String getDescription() { return description; }
}
