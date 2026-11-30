package com.minibank.transfer;

import java.util.*;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class TransferTransactions {
    private final TransferRepository transfers;private final JdbcTemplate jdbc;private final TransferOutbox outbox;
    public TransferTransactions(TransferRepository transfers,JdbcTemplate jdbc,TransferOutbox outbox) { this.transfers=transfers;this.jdbc=jdbc;this.outbox=outbox; }
    @Transactional
    public TransferResponse prepare(CreateTransferRequest request,String key,String subject,UUID customer) {
        boolean postgres=Boolean.TRUE.equals(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>) c -> c.getMetaData().getDatabaseProductName().equals("PostgreSQL")));
        if(postgres) jdbc.update("insert into transfer_request_locks(owner_subject) values(?) on conflict(owner_subject) do nothing",subject);
        else jdbc.update("merge into transfer_request_locks(owner_subject) key(owner_subject) values(?)",subject);
        jdbc.queryForList("select owner_subject from transfer_request_locks where owner_subject=? for update",subject);
        var prior=transfers.findByOwnerSubjectAndIdempotencyKey(subject,key);
        if(prior.isPresent()) { requireSame(prior.get(),request,customer);return TransferResponse.from(prior.get()); }
        return TransferResponse.from(transfers.saveAndFlush(new Transfer(request,subject,customer,key)));
    }
    static void requireSame(Transfer transfer,CreateTransferRequest request,UUID customer) {
        if(!transfer.matches(request,customer)) throw new TransferProblem(409,"IDEMPOTENCY_CONFLICT","Idempotency key was used for another transfer request");
    }
    @Transactional public Optional<TransferWork> claim(UUID id) {
        var transfer=transfers.lock(id).orElseThrow(TransferProblem::missing);
        if(!transfer.available()) return Optional.empty();
        var work=transfer.claim();transfers.flush();return Optional.of(work);
    }
    @Transactional public void finish(TransferWork work,AccountPostingClient.Outcome outcome) {
        var transfer=transfers.lock(work.id()).orElseThrow(TransferProblem::missing);
        if(!transfer.holds(work.leaseId())) return;
        if("POSTED".equals(outcome.status())) {
            transfer.complete(outcome.operation().createdAt());transfers.flush();outbox.completed(transfer);
        } else if("REJECTED".equals(outcome.status())) { transfer.fail(outcome.errorCode(),outcome.errorStatus());transfers.flush(); }
        else throw new IllegalArgumentException("Terminal receipt required");
    }
    @Transactional public void pending(TransferWork work,String code) {
        var transfer=transfers.lock(work.id()).orElseThrow(TransferProblem::missing);
        if(transfer.holds(work.leaseId())) { transfer.pending(code);transfers.flush(); }
    }
}
