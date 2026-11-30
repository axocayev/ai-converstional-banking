package com.minibank.card;

import java.util.*;
import org.springframework.data.domain.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.transaction.annotation.Transactional;
public interface CardOrderRepository extends JpaRepository<CardOrder,UUID> {
    Optional<CardOrder> findByOwnerSubjectAndIdempotencyKey(String ownerSubject,String idempotencyKey);
    List<CardOrder> findTop100ByOwnerSubjectAndCustomerIdOrderByCreatedAtDesc(String subject,UUID customerId);
    Page<CardOrder> findByStatus(CardOrderStatus status,Pageable page);
    Page<CardOrder> findByStatusAndCustomerIdIn(CardOrderStatus status,Collection<UUID> ids,Pageable page);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select o from CardOrder o where o.id=:id") Optional<CardOrder> lockById(UUID id);
    @Transactional @Modifying(clearAutomatically=true)
    @Query("update CardOrder o set o.customerId=:customer where o.ownerSubject=:subject and o.customerId is null")
    int bindLegacy(String subject,UUID customer);
}
