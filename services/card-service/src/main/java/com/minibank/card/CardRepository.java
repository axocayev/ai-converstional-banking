package com.minibank.card;

import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
public interface CardRepository extends JpaRepository<Card,UUID> {
    List<Card> findTop100ByOwnerSubjectAndCustomerIdOrderByCreatedAtDesc(String subject,UUID customerId);
    Optional<Card> findByIdAndOwnerSubjectAndCustomerId(UUID id,String subject,UUID customerId);
    Optional<Card> findByOrderId(UUID orderId);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select c from Card c where c.id=:id and c.ownerSubject=:subject and c.customerId=:customer")
    Optional<Card> lockOwned(UUID id,String subject,UUID customer);
}
