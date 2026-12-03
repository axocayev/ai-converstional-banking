package com.minibank.transfer;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="transfers")
public class Transfer {
    @Id private UUID id;
    @Column(nullable=false,updatable=false) private String ownerSubject;
    private UUID customerId;
    @Column(nullable=false,updatable=false) private UUID sourceAccountId;
    @Column(nullable=false,updatable=false) private UUID destinationAccountId;
    @Column(nullable=false,updatable=false,precision=19,scale=2) private BigDecimal amount;
    @Column(nullable=false,updatable=false,length=3) private String currency;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private TransferStatus status;
    @Column(nullable=false,updatable=false,length=128) private String idempotencyKey;
    @Column(nullable=false,updatable=false,unique=true,length=50) private String reference;
    @Column(nullable=false,updatable=false,unique=true) private UUID operationId;
    @Column(nullable=false,updatable=false) private Instant createdAt;
    @Column(nullable=false) private Instant updatedAt;
    private Instant completedAt;
    private Instant failedAt;
    @Column(length=80) private String failureCode;
    private Integer failureHttpStatus;
    private Instant nextAttemptAt;
    private UUID leaseId;
    private Instant leaseUntil;
    @Column(nullable=false) private int attempts;
    @Version private Long version;
    protected Transfer() {}
    Transfer(CreateTransferRequest request,String subject,UUID customer,String key) {
        id=UUID.randomUUID(); operationId=UUID.randomUUID(); ownerSubject=subject; customerId=customer;
        sourceAccountId=request.sourceAccountId(); destinationAccountId=request.destinationAccountId();
        amount=request.amount().setScale(2,java.math.RoundingMode.UNNECESSARY); currency=request.currency();
        status=TransferStatus.PENDING; idempotencyKey=key; reference="MBT-"+id;
        createdAt=Instant.now(); updatedAt=createdAt; nextAttemptAt=createdAt;
    }
    boolean matches(CreateTransferRequest request,UUID customer) {
        return customer.equals(customerId) && sourceAccountId.equals(request.sourceAccountId()) && destinationAccountId.equals(request.destinationAccountId())
                && amount.compareTo(request.amount())==0 && currency.equals(request.currency());
    }
    boolean available() { return status==TransferStatus.PENDING && (leaseUntil==null || !leaseUntil.isAfter(Instant.now())); }
    TransferWork claim() {
        if(!available()) throw new IllegalStateException("Transfer is not available");
        leaseId=UUID.randomUUID(); leaseUntil=Instant.now().plusSeconds(60); attempts++; updatedAt=Instant.now();
        return new TransferWork(id,operationId,"transfer:"+id,sourceAccountId,destinationAccountId,amount,currency,"MiniBank transfer "+reference,leaseId,createdAt);
    }
    boolean holds(UUID lease) { return status==TransferStatus.PENDING && lease.equals(leaseId); }
    void complete(Instant bookedAt) { requirePending(); status=TransferStatus.COMPLETED; completedAt=bookedAt; failureCode=null; failureHttpStatus=null; release(); }
    void fail(String code,int http) { requirePending(); status=TransferStatus.FAILED; failureCode=code; failureHttpStatus=http; failedAt=Instant.now(); release(); }
    void pending(String code) { requirePending(); failureCode=code; nextAttemptAt=Instant.now().plusSeconds(Math.min(300,5L<<Math.min(attempts,5))); leaseId=null;leaseUntil=null;updatedAt=Instant.now(); }
    private void requirePending() { if(status!=TransferStatus.PENDING) throw new IllegalStateException("Transfer outcome is final"); }
    private void release() { nextAttemptAt=null; leaseId=null;leaseUntil=null;updatedAt=Instant.now(); }
    public UUID getId() { return id; }
    public String getOwnerSubject() { return ownerSubject; }
    public UUID getCustomerId() { return customerId; }
    public UUID getSourceAccountId() { return sourceAccountId; }
    public UUID getDestinationAccountId() { return destinationAccountId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public TransferStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getReference() { return reference; }
    public UUID getOperationId() { return operationId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getFailedAt() { return failedAt; }
    public String getFailureCode() { return failureCode; }
    public Integer getFailureHttpStatus() { return failureHttpStatus; }
    public int getAttempts() { return attempts; }
}
