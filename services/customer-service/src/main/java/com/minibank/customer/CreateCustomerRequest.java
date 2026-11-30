package com.minibank.customer;

import jakarta.validation.constraints.*;

public record CreateCustomerRequest(
        @NotBlank @Size(max = 120) String firstName,
        @NotBlank @Size(max = 120) String lastName,
        @NotBlank @Email @Size(max = 254) String email,
        @Pattern(regexp = "\\+[1-9][0-9]{7,14}", message = "must be an E.164 phone number") String phone) {}
