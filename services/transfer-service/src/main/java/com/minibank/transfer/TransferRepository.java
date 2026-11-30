package com.minibank.transfer;

import java.util.*;
import org.springframework.data.domain.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.transaction.annotation.Transactional;
public interface TransferRepository extends JpaRepository<Transfer,UUID> {
    Page<Transfer> findByCustomerId(UUID customerId,Pageable page);
    List<Transfer> findTop100ByOwnerSubjectAndCustomerIdOrderByCreatedAtDesc(String subject,UUID customer);
    Optional<Transfer> findByIdAndOwnerSubjectAndCustomerId(UUID id,String subject,UUID customer);
    Optional<Transfer> findByOperationIdAndOwnerSubjectAndCustomerId(UUID operationId,String subject,UUID customer);
    Optional<Transfer> findByOwnerSubjectAndIdempotencyKey(String subject,String key);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select t from Transfer t where t.id=:id") Optional<Transfer> lock(UUID id);
    @Transactional @Modifying(clearAutomatically=true)
    @Query("update Transfer t set t.customerId=:customer where t.ownerSubject=:subject and t.customerId is null") int bindLegacyOwnership(String subject,UUID customer);
}
