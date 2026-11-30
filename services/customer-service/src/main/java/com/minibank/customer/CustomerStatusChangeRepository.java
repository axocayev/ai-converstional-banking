package com.minibank.customer;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerStatusChangeRepository extends JpaRepository<CustomerStatusChange, UUID> {}
