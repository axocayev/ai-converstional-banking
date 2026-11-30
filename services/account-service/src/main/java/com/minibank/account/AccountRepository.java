package com.minibank.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AccountRepository extends JpaRepository<Account, UUID> {
    Optional<Account> findByAccountNumber(String accountNumber);
    Page<Account> findByCustomerId(UUID customerId,Pageable page);
    List<Account> findTop100ByOwnerSubjectAndCustomerIdOrderByCreatedAtDesc(String ownerSubject, UUID customerId);
    Optional<Account> findByIdAndOwnerSubjectAndCustomerId(UUID id, String ownerSubject, UUID customerId);
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Account e set e.customerId = :customerId where e.ownerSubject = :subject and e.customerId is null")
    int bindLegacyOwnership(@Param("subject") String subject, @Param("customerId") UUID customerId);
    Optional<Account> findFirstByOwnerSubjectOrderByCreatedAtAscIdAsc(String ownerSubject);
    boolean existsByIdAndCustomerId(UUID id, UUID customerId);
}
