package com.minibank.foundation;

import java.util.UUID;

@FunctionalInterface
public interface AccountOwnershipClient {
    void requireOwned(UUID accountId);
}
