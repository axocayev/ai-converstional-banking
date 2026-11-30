package com.minibank.loan;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class LoanTransactions {
 private final LoanApplicationRepository applications;private final LoanProductRepository products;private final LoanRepository loans;private final LoanAuditRepository audit;private final JdbcTemplate jdbc;
 public LoanTransactions(LoanApplicationRepository applications,LoanProductRepository products,LoanRepository loans,LoanAuditRepository audit,JdbcTemplate jdbc) { this.applications=applications;this.products=products;this.loans=loans;this.audit=audit;this.jdbc=jdbc; }
 @Transactional public LoanApplicationResponse submit(CreateLoanApplicationRequest request,String key,String subject,UUID customer) {
    boolean postgres=Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>) c -> c.getMetaData().getDatabaseProductName().equals("PostgreSQL")));
    if(postgres) jdbc.update("insert into loan_submission_locks(owner_subject) values(?) on conflict(owner_subject) do nothing",subject);
    else jdbc.update("merge into loan_submission_locks(owner_subject) key(owner_subject) values(?)",subject);
    jdbc.queryForList("select owner_subject from loan_submission_locks where owner_subject=? for update",subject);
    var existing=applications.findByOwnerSubjectAndIdempotencyKey(subject,key);
    if(existing.isPresent()) { requireSame(existing.get(),request,customer);return LoanApplicationResponse.from(existing.get()); }
    var product=products.findById(request.productId()).orElseThrow(() -> new LoanProblem(404,"LOAN_PRODUCT_NOT_FOUND","Loan product not found"));
    var application=applications.saveAndFlush(new LoanApplication(request,product,subject,customer,key));
    audit.saveAndFlush(new LoanDecisionAudit(application.getId(),"SUBMITTED",subject,null));return LoanApplicationResponse.from(application);
 }
 static void requireSame(LoanApplication application,CreateLoanApplicationRequest request,UUID customer) { if(!application.matches(request,customer)) throw new LoanProblem(409,"IDEMPOTENCY_CONFLICT","Key was used for another loan application"); }
 @Transactional public void approve(UUID id,String actor) {
    var application=applications.lock(id).orElseThrow(LoanProblem::missing);
    if(application.getStatus()==ApplicationStatus.APPROVED || application.getStatus()==ApplicationStatus.DISBURSED) return;
    application.approve(actor);applications.flush();enqueue(id,"LoanApproved");audit.saveAndFlush(new LoanDecisionAudit(id,"APPROVED",actor,"Simulated approval; no credit scoring"));
 }
 @Transactional public void reject(UUID id,String actor,String reason) {
    var application=applications.lock(id).orElseThrow(LoanProblem::missing);
    if(application.getStatus()==ApplicationStatus.REJECTED && application.getRejectionReason().equals(reason.strip())) return;
    application.reject(actor,reason);applications.flush();audit.saveAndFlush(new LoanDecisionAudit(id,"REJECTED",actor,reason.strip()));
 }
 @Transactional public Optional<DisbursementWork> claim(UUID id) {
    var application=applications.lock(id).orElseThrow(LoanProblem::missing);
    if(!application.available()) return Optional.empty();var work=application.claim();applications.flush();return Optional.of(work);
 }
 @Transactional public void finish(DisbursementWork work,LoanAccountClient.Outcome outcome) {
    var application=applications.lock(work.applicationId()).orElseThrow(LoanProblem::missing);
    if(!application.holds(work.leaseId())) return;
    if("POSTED".equals(outcome.status())) {
        loans.saveAndFlush(new Loan(application,outcome.operation().createdAt()));application.disbursed();applications.flush();enqueue(application.getId(),"LoanDisbursed");
        audit.saveAndFlush(new LoanDecisionAudit(application.getId(),"DISBURSED","service:loan-service",null));
    } else if("REJECTED".equals(outcome.status())) {
        application.failed(outcome.errorCode(),outcome.errorStatus());applications.flush();
        audit.saveAndFlush(new LoanDecisionAudit(application.getId(),"DISBURSEMENT_FAILED","service:loan-service",outcome.errorCode()));
    } else throw new IllegalArgumentException("Terminal receipt required");
 }
 @Transactional public void pending(DisbursementWork work,String code) { var application=applications.lock(work.applicationId()).orElseThrow(LoanProblem::missing);if(application.holds(work.leaseId())) {application.pending(code);applications.flush();} }
 private void enqueue(UUID aggregate,String type) {
    UUID id=UUID.randomUUID();var now=java.time.Instant.now();
    var event=new com.minibank.foundation.DomainEventEnvelope(id,type,1,aggregate,now,org.slf4j.MDC.get("correlationId"),Map.of("currency","AZN"));
    String json=new tools.jackson.databind.ObjectMapper().writeValueAsString(event);
    jdbc.update("insert into loan_outbox(id,payload,created_at,next_attempt_at,attempts) values(?,?,?,?,0)",id,json,java.sql.Timestamp.from(now),java.sql.Timestamp.from(now));
 }
}
