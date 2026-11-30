package com.minibank.loan;

import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.domain.*;
public interface LoanApplicationRepository extends JpaRepository<LoanApplication,UUID> {
    Optional<LoanApplication> findByOwnerSubjectAndIdempotencyKey(String subject,String key);
    Optional<LoanApplication> findByIdAndOwnerSubjectAndCustomerId(UUID id,String subject,UUID customer);
    Page<LoanApplication> findByOwnerSubjectAndCustomerId(String subject,UUID customer,Pageable page);
    Page<LoanApplication> findByStatus(ApplicationStatus status,Pageable page);
    Page<LoanApplication> findByStatusAndCustomerIdIn(ApplicationStatus status,java.util.Collection<UUID> customerIds,Pageable page);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select a from LoanApplication a where a.id=:id") Optional<LoanApplication> lock(UUID id);
}
