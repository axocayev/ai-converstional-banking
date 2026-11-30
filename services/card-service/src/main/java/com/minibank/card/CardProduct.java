package com.minibank.card;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
@Entity @Table(name="card_products")
public class CardProduct {
    @Id private UUID id;
    @Column(nullable=false,length=80) private String name;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private CardType type;
    @Column(nullable=false,length=3) private String currency;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal annualFee;
    @Column(nullable=false) private boolean active;
    protected CardProduct() {}
    CardProduct(UUID id,String name,BigDecimal annualFee,boolean active){this.id=id;this.name=name;this.type=CardType.DEBIT;this.currency="AZN";this.annualFee=annualFee;this.active=active;}
    void update(String name,BigDecimal annualFee,boolean active){this.name=name;this.annualFee=annualFee;this.active=active;}
    void deactivate(){this.active=false;}
    public UUID getId() { return id; }
    public String getName() { return name; }
    public CardType getType() { return type; }
    public String getCurrency() { return currency; }
    public BigDecimal getAnnualFee() { return annualFee; }
    public boolean isActive() { return active; }
}
