package com.minibank.card;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;
public record CreateCardOrderRequest(@NotNull UUID accountId, @NotNull UUID productId) {}
