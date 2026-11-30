package com.minibank.loan;

import jakarta.validation.constraints.*;
public record RejectLoanRequest(@NotBlank @Size(max=250) String reason) {}
