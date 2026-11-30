package com.minibank.customer;

import java.time.Instant;
import java.util.UUID;

public record CustomerResponse(UUID id, String keycloakUserId, String customerNumber,
        String firstName, String lastName, String email, String phone, CustomerStatus status,
        Instant createdAt, Instant updatedAt, long version) {}
