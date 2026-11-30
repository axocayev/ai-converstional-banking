package com.minibank.customer;

import java.time.Instant;
import java.util.UUID;

public record CustomerEligibilityResponse(UUID customerId, CustomerStatus status,
        boolean eligible, String reason, Instant evaluatedAt) {}
