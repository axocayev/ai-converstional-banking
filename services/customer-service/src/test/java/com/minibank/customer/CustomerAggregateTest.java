package com.minibank.customer;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CustomerAggregateTest {
    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private Customer customer() { return new Customer(UUID.randomUUID(), "subject", "MB0000000001",
            new CreateCustomerRequest("  Ada ", " Lovelace ", " ADA@EXAMPLE.TEST ", null), now); }
    @Test void normalizesContactDataAndStartsActive() {
        var c = customer();
        assertEquals("Ada", c.getFirstName()); assertEquals("Lovelace", c.getLastName());
        assertEquals("ada@example.test", c.getEmail()); assertEquals(CustomerStatus.ACTIVE, c.getStatus());
        assertEquals(now, c.getCreatedAt()); assertEquals(now, c.getUpdatedAt());
    }
    @Test void partialUpdatePreservesImmutableIdentityAndOmittedFields() {
        var c = customer(); var id = c.getId();
        c.update(new UpdateCustomerRequest("Grace", null, null, "+994500000001", 0L), now.plusSeconds(1));
        assertEquals(id, c.getId()); assertEquals("subject", c.getKeycloakUserId());
        assertEquals("MB0000000001", c.getCustomerNumber()); assertEquals("Lovelace", c.getLastName());
        assertEquals(now, c.getCreatedAt()); assertEquals(now.plusSeconds(1), c.getUpdatedAt());
    }
    @Test void blockingPreventsChangesAndStatusChangesAreIdempotent() {
        var c = customer(); assertTrue(c.changeStatus(CustomerStatus.BLOCKED, 0, now.plusSeconds(1)));
        assertFalse(c.changeStatus(CustomerStatus.BLOCKED, 0, now.plusSeconds(2)));
        assertEquals("CUSTOMER_BLOCKED", assertThrows(CustomerProblem.class,
                () -> c.update(new UpdateCustomerRequest("Other", null, null, null, 0L), now)).code());
        assertTrue(c.changeStatus(CustomerStatus.ACTIVE, 0, now.plusSeconds(3))); c.requireActive();
    }
    @Test void rejectsStaleVersions() {
        assertEquals("CUSTOMER_VERSION_CONFLICT", assertThrows(CustomerProblem.class, () -> customer().requireVersion(99)).code());
    }
}
