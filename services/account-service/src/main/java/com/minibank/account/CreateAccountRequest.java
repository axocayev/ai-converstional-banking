package com.minibank.account;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.UUID;

public record CreateAccountRequest(
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency) {}
