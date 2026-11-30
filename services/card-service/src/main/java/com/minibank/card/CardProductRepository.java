package com.minibank.card;

import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
public interface CardProductRepository extends JpaRepository<CardProduct,UUID> {
    List<CardProduct> findByActiveTrueOrderByAnnualFeeAsc();
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select p from CardProduct p where p.id=:id")
    Optional<CardProduct> lockById(UUID id);
}
