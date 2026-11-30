package com.minibank.customer;

import jakarta.validation.constraints.*;

public record ChangeCustomerStatusRequest(@NotNull CustomerStatus status,
        @NotBlank @Size(max = 250) String reason, @NotNull @PositiveOrZero Long version) {}
