package com.minibank.loan;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.*;
public interface LoanRepository extends JpaRepository<Loan,UUID> {
    Page<Loan> findByOwnerSubjectAndCustomerId(String subject,UUID customer,Pageable page);
    Optional<Loan> findByIdAndOwnerSubjectAndCustomerId(UUID id,String subject,UUID customer);
}
