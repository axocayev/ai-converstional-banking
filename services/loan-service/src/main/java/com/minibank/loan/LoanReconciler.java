package com.minibank.loan;

import java.util.UUID;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
@Component @ConditionalOnProperty(name="minibank.loans.reconciliation-enabled",havingValue="true",matchIfMissing=true)
public class LoanReconciler {
 private final JdbcTemplate jdbc;private final LoanDisbursementProcessor processor;
 public LoanReconciler(JdbcTemplate jdbc,LoanDisbursementProcessor processor) { this.jdbc=jdbc;this.processor=processor; }
 @Scheduled(fixedDelayString="${minibank.loans.reconcile-delay-ms:5000}") public void reconcile() {
    var now=Timestamp.from(Instant.now());var ids=jdbc.queryForList("select id from loan_applications where status='APPROVED' and disbursement_status='PENDING' and next_attempt_at<=? and (lease_until is null or lease_until<=?) order by next_attempt_at,id limit 20",UUID.class,now,now);
    for(UUID id:ids) try {processor.advance(id);} catch(RuntimeException e) {org.slf4j.LoggerFactory.getLogger(getClass()).warn("Loan reconciliation unavailable applicationId={} failureType={}",id,e.getClass().getSimpleName());}
 }
}
