package com.minibank.account;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OperationRepository extends org.springframework.data.repository.Repository<AccountOperation, UUID> {
    Optional<AccountOperation> findById(UUID id);
    Optional<AccountOperation> findByIdempotencyKey(String key);
    boolean existsByTypeAndReferenceId(OperationType type, UUID referenceId);
}
