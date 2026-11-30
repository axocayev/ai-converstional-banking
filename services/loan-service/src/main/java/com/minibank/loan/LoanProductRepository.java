package com.minibank.loan;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.*;
public interface LoanProductRepository extends JpaRepository<LoanProduct,UUID> { Page<LoanProduct> findByActiveTrue(Pageable page); }
