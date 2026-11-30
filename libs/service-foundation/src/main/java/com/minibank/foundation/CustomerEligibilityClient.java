package com.minibank.foundation;

import java.util.UUID;

@FunctionalInterface
public interface CustomerEligibilityClient {
    void requireEligible(UUID customerId);
}
