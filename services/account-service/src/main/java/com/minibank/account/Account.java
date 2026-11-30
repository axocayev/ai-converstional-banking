package com.minibank.account;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class Account {
    @Id private UUID id;
    @Column(nullable = false, updatable = false, length = 255) private String ownerSubject;
    @Column private UUID customerId;
    @Column(nullable = false, unique = true, updatable = false, length = 24) private String accountNumber;
    @Column(nullable = false, updatable = false, length = 3) private String currency;
    @Column(nullable = false, precision = 19, scale = 2) private BigDecimal balance;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private AccountStatus status;
    @Version private Long version;
    @Column(nullable = false, updatable = false) private Instant createdAt;
    protected Account() {}
    public Account(CreateAccountRequest request, String owner, UUID customerId, String number) {
        Money.currency(request.currency());
        id = UUID.randomUUID(); ownerSubject = owner; this.customerId = customerId;
        accountNumber = number; currency = request.currency(); balance = Money.ZERO;
        status = AccountStatus.ACTIVE; createdAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
    String ownerSubject() { return ownerSubject; }
    public UUID getId() { return id; }
    public UUID getCustomerId() { return customerId; }
    public String getAccountNumber() { return accountNumber; }
    public String getCurrency() { return currency; }
    public BigDecimal getBalance() { return balance; }
    public AccountStatus getStatus() { return status; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
}
