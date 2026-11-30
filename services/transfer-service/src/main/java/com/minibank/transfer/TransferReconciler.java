package com.minibank.transfer;

import java.util.UUID;
import java.time.Instant;
import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
@Component @ConditionalOnProperty(name="minibank.transfers.reconciliation-enabled",havingValue="true",matchIfMissing=true)
public class TransferReconciler {
    private final JdbcTemplate jdbc;private final TransferProcessor processor;
    public TransferReconciler(JdbcTemplate jdbc,TransferProcessor processor) { this.jdbc=jdbc;this.processor=processor; }
    @Scheduled(fixedDelayString="${minibank.transfers.reconcile-delay-ms:5000}")
    public void reconcile() {
        var now=Timestamp.from(Instant.now());
        var ids=jdbc.queryForList("select id from transfers where status='PENDING' and next_attempt_at<=? and (lease_until is null or lease_until<=?) order by next_attempt_at,id limit 20",UUID.class,now,now);
        for(UUID id:ids) { try { processor.advance(id,null); } catch(RuntimeException ex) { org.slf4j.LoggerFactory.getLogger(getClass()).warn("Transfer reconciliation unavailable transferId={} failureType={}",id,ex.getClass().getSimpleName()); } }
    }
}
