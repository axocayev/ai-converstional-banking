package com.minibank.loan;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
@Entity @Table(name="loan_applications")
public class LoanApplication {
    @Id private UUID id;
    @Column(nullable=false,updatable=false) private String ownerSubject;
    @Column(nullable=false,updatable=false) private UUID customerId;
    @Column(nullable=false,updatable=false) private UUID productId;
    @Column(nullable=false,updatable=false) private UUID disbursementAccountId;
    @Column(nullable=false,updatable=false,precision=19,scale=2) private BigDecimal amount;
    @Column(nullable=false,updatable=false) private int termMonths;
    @Column(nullable=false,updatable=false,precision=9,scale=4) private BigDecimal annualInterestRate;
    @Column(nullable=false,updatable=false,precision=19,scale=2) private BigDecimal monthlyPayment;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private ApplicationStatus status;
    @Column(nullable=false,updatable=false,length=128) private String idempotencyKey;
    @Column(nullable=false,updatable=false,unique=true) private UUID operationId;
    @Column(nullable=false,updatable=false) private Instant createdAt;
    @Column(nullable=false) private Instant updatedAt;
    private Instant decidedAt;
    private String decidedBy;
    @Column(length=250) private String rejectionReason;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private DisbursementStatus disbursementStatus;
    @Column(length=80) private String failureCode;
    private Integer failureHttpStatus;
    private Instant nextAttemptAt;
    private UUID leaseId;
    private Instant leaseUntil;
    @Column(nullable=false) private int attempts;
    @Version private Long version;
    protected LoanApplication() {}
    LoanApplication(CreateLoanApplicationRequest request,LoanProduct product,String subject,UUID customer,String key) {
        product.validate(request.amount(),request.termMonths());id=UUID.randomUUID();operationId=UUID.randomUUID();ownerSubject=subject;customerId=customer;
        productId=product.getId();disbursementAccountId=request.disbursementAccountId();amount=request.amount().setScale(2,java.math.RoundingMode.UNNECESSARY);termMonths=request.termMonths();
        annualInterestRate=product.getAnnualInterestRate();monthlyPayment=AnnuityCalculator.payment(amount,annualInterestRate,termMonths);
        status=ApplicationStatus.SUBMITTED;disbursementStatus=DisbursementStatus.NOT_STARTED;idempotencyKey=key;createdAt=Instant.now();updatedAt=createdAt;
    }
    boolean matches(CreateLoanApplicationRequest r,UUID customer) { return customerId.equals(customer) && productId.equals(r.productId()) && disbursementAccountId.equals(r.disbursementAccountId()) && amount.compareTo(r.amount())==0 && termMonths==r.termMonths(); }
    void approve(String actor) { requireSubmitted();status=ApplicationStatus.APPROVED;decidedAt=Instant.now();decidedBy=actor;updatedAt=decidedAt;disbursementStatus=DisbursementStatus.PENDING;nextAttemptAt=decidedAt; }
    void reject(String actor,String reason) { requireSubmitted();status=ApplicationStatus.REJECTED;decidedAt=Instant.now();decidedBy=actor;rejectionReason=reason.strip();updatedAt=decidedAt; }
    private void requireSubmitted() { if(status!=ApplicationStatus.SUBMITTED) throw new LoanProblem(409,"LOAN_DECISION_CONFLICT","Only submitted applications may receive a decision"); }
    boolean available() { return status==ApplicationStatus.APPROVED && disbursementStatus==DisbursementStatus.PENDING && (leaseUntil==null || !leaseUntil.isAfter(Instant.now())); }
    DisbursementWork claim() { if(!available()) throw new IllegalStateException("Disbursement unavailable");leaseId=UUID.randomUUID();leaseUntil=Instant.now().plusSeconds(60);attempts++;updatedAt=Instant.now();return new DisbursementWork(id,operationId,disbursementAccountId,amount,"AZN","Loan application "+id,"loan:"+id,leaseId); }
    boolean holds(UUID lease) { return status==ApplicationStatus.APPROVED && disbursementStatus==DisbursementStatus.PENDING && lease.equals(leaseId); }
    void disbursed() { status=ApplicationStatus.DISBURSED;disbursementStatus=DisbursementStatus.COMPLETED;failureCode=null;failureHttpStatus=null;release(); }
    void failed(String code,int status) { disbursementStatus=DisbursementStatus.FAILED;failureCode=code;failureHttpStatus=status;release(); }
    void pending(String code) { failureCode=code;leaseId=null;leaseUntil=null;nextAttemptAt=Instant.now().plusSeconds(5L<<Math.min(attempts,5));updatedAt=Instant.now(); }
    private void release() { leaseId=null;leaseUntil=null;nextAttemptAt=null;updatedAt=Instant.now(); }
    public UUID getId() { return id; } public String getOwnerSubject() { return ownerSubject; }
    public UUID getCustomerId() { return customerId; } public UUID getProductId() { return productId; }
    public UUID getDisbursementAccountId() { return disbursementAccountId; } public BigDecimal getAmount() { return amount; }
    public int getTermMonths() { return termMonths; } public BigDecimal getAnnualInterestRate() { return annualInterestRate; }
    public BigDecimal getMonthlyPayment() { return monthlyPayment; } public ApplicationStatus getStatus() { return status; }
    public UUID getOperationId() { return operationId; } public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getCreatedAt() { return createdAt; } public Instant getDecidedAt() { return decidedAt; }
    public String getDecidedBy() { return decidedBy; } public String getRejectionReason() { return rejectionReason; }
    public DisbursementStatus getDisbursementStatus() { return disbursementStatus; } public String getFailureCode() { return failureCode; }
    public Integer getFailureHttpStatus() { return failureHttpStatus; }
}
