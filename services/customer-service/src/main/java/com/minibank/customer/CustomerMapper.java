package com.minibank.customer;

import org.springframework.stereotype.Component;

@Component
public class CustomerMapper {
    public CustomerResponse response(Customer c) {
        return new CustomerResponse(c.getId(), c.getKeycloakUserId(), c.getCustomerNumber(), c.getFirstName(),
                c.getLastName(), c.getEmail(), c.getPhone(), c.getStatus(), c.getCreatedAt(), c.getUpdatedAt(), c.getVersion() == null ? 0 : c.getVersion());
    }
}
