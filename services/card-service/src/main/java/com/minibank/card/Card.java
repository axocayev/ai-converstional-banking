package com.minibank.card;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.YearMonth;
import java.security.SecureRandom;
import java.util.UUID;
@Entity @Table(name="cards")
public class Card {
    private static final SecureRandom RANDOM = new SecureRandom();
    @Id private UUID id;
    @Column(nullable=false,updatable=false) private String ownerSubject;
    @Column(nullable=false,updatable=false) private UUID customerId;
    @Column(nullable=false,updatable=false) private UUID accountId;
    @Column(nullable=false,updatable=false) private UUID productId;
    @Column(nullable=false,updatable=false,unique=true) private UUID orderId;
    @Column(nullable=false,updatable=false,length=19) private String maskedNumber;
    @Column(nullable=false,updatable=false,length=7) private String expiry;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private CardStatus status;
    @Column(nullable=false,updatable=false) private Instant createdAt;
    @Column(nullable=false) private Instant updatedAt;
    private Instant activatedAt;
    @Version private Long version;
    protected Card() {}
    Card(CardOrder order) {
        if(order.getStatus()!=CardOrderStatus.APPROVED || order.getCustomerId()==null) throw new IllegalStateException("Approved canonical order required");
        id=UUID.randomUUID(); ownerSubject=order.getOwnerSubject(); customerId=order.getCustomerId(); accountId=order.getAccountId();
        productId=order.getProductId(); orderId=order.getId();
        // Generate only four synthetic display digits. There is no underlying PAN, CVV or PIN.
        maskedNumber="**** **** **** %04d".formatted(RANDOM.nextInt(10000));
        expiry=YearMonth.now(java.time.Clock.systemUTC()).plusYears(3).toString();
        status=CardStatus.INACTIVE; createdAt=Instant.now(); updatedAt=createdAt;
    }
    void activate() {
        if (status==CardStatus.BLOCKED) throw new CardProblem(409,"CARD_BLOCKED","Blocked cards cannot be activated");
        if (YearMonth.parse(expiry).isBefore(YearMonth.now(java.time.Clock.systemUTC()))) throw new CardProblem(409,"CARD_EXPIRED","Card has expired");
        if (status==CardStatus.INACTIVE) { status=CardStatus.ACTIVE; activatedAt=Instant.now(); updatedAt=activatedAt; }
    }
    public UUID getId() { return id; }
    public String getOwnerSubject() { return ownerSubject; }
    public UUID getCustomerId() { return customerId; }
    public UUID getAccountId() { return accountId; }
    public UUID getProductId() { return productId; }
    public UUID getOrderId() { return orderId; }
    public String getMaskedNumber() { return maskedNumber; }
    public String getExpiry() { return expiry; }
    public CardStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getActivatedAt() { return activatedAt; }
    public Long getVersion() { return version; }
}
