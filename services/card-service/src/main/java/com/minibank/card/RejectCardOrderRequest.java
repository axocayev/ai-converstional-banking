package com.minibank.card;

import jakarta.validation.constraints.*;
public record RejectCardOrderRequest(@NotBlank @Size(max=250) String reason) {}
