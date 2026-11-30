package com.minibank.card;

import java.util.UUID;
import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonFormat;
public record CardProductResponse(UUID id, String name, CardType type, String currency,
        @JsonFormat(shape=JsonFormat.Shape.STRING) BigDecimal annualFee, boolean active) {
    static CardProductResponse from(CardProduct p) { return new CardProductResponse(p.getId(),p.getName(),p.getType(),p.getCurrency(),p.getAnnualFee(),p.isActive()); }
}
