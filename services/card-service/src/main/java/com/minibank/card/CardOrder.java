package com.minibank.card;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="card_orders")
public class CardOrder {
    @Id private UUID id;
    @Column(nullable=false,updatable=false) private String ownerSubject;
    private UUID customerId;
    @Column(nullable=false,updatable=false) private UUID accountId;
    @Column(nullable=false,updatable=false) private UUID productId;
    @Column(nullable=false,updatable=false,length=128) private String idempotencyKey;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private CardOrderStatus status;
    @Column(nullable=false,updatable=false) private Instant createdAt;
    @Column(nullable=false) private Instant updatedAt;
    @Column(nullable=false,updatable=false) private String createdBy;
    private Instant reviewedAt;
    private String reviewedBy;
    @Column(length=250) private String rejectionReason;
    @Version private Long version;
    protected CardOrder() {}
    CardOrder(CreateCardOrderRequest request, String subject, UUID customer, String key) {
        id=UUID.randomUUID(); ownerSubject=subject; customerId=customer; accountId=request.accountId(); productId=request.productId();
        idempotencyKey=key; status=CardOrderStatus.REQUESTED; createdAt=Instant.now(); updatedAt=createdAt; createdBy=subject;
    }
    void bind(UUID customer) { if (customerId==null) customerId=customer; }
    void approve(String operator) { requireRequested(); status=CardOrderStatus.APPROVED; review(operator); }
    void issue() { if (status!=CardOrderStatus.APPROVED) throw new IllegalStateException("Approval required"); status=CardOrderStatus.ISSUED; updatedAt=Instant.now(); }
    void reject(String operator,String reason) { requireRequested(); status=CardOrderStatus.REJECTED; rejectionReason=reason.strip(); review(operator); }
    private void review(String operator) { reviewedBy=operator; reviewedAt=Instant.now(); updatedAt=reviewedAt; }
    private void requireRequested() { if (status!=CardOrderStatus.REQUESTED) throw new CardProblem(409,"CARD_ORDER_STATE_CONFLICT","Only requested orders may be reviewed"); }
    public UUID getId() { return id; }
    public String getOwnerSubject() { return ownerSubject; }
    public UUID getCustomerId() { return customerId; }
    public UUID getAccountId() { return accountId; }
    public UUID getProductId() { return productId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public CardOrderStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getCreatedBy() { return createdBy; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewedBy() { return reviewedBy; }
    public String getRejectionReason() { return rejectionReason; }
    public Long getVersion() { return version; }
}
