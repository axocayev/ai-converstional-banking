package com.minibank.customer;

import jakarta.validation.constraints.*;

/** Null profile fields mean unchanged. Ownership and status are deliberately absent. */
@ValidCustomerPatch
public record UpdateCustomerRequest(
        @Size(min = 1, max = 120) @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") String firstName,
        @Size(min = 1, max = 120) @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") String lastName,
        @Size(min = 3, max = 254) @Email String email,
        @Pattern(regexp = "\\+[1-9][0-9]{7,14}", message = "must be an E.164 phone number") String phone,
        @NotNull @PositiveOrZero Long version){}
