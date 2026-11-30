package com.minibank.loan;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.*;
public interface LoanAuditRepository extends JpaRepository<LoanDecisionAudit,UUID> { Page<LoanDecisionAudit> findByApplicationId(UUID id,Pageable page); }
