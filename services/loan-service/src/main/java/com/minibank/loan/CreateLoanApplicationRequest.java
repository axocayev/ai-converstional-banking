package com.minibank.loan;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.UUID;
public record CreateLoanApplicationRequest(@NotNull UUID productId,@NotNull UUID disbursementAccountId,
        @NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount,@NotNull @Min(1) @Max(360) Integer termMonths) {}
