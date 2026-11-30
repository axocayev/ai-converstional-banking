package com.minibank.loan;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;
@Entity @Table(name="loan_products")
public class LoanProduct {
    @Id private UUID id;
    @Column(nullable=false,length=80) private String name;
    @Column(nullable=false,precision=9,scale=4) private BigDecimal annualInterestRate;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal minAmount;
    @Column(nullable=false,precision=19,scale=2) private BigDecimal maxAmount;
    @Column(nullable=false) private int minTermMonths;
    @Column(nullable=false) private int maxTermMonths;
    @Column(nullable=false) private boolean active;
    protected LoanProduct() {}
    LoanProduct(UUID id,LoanProductAdminController.Input i){this.id=id;update(i);}
    void update(LoanProductAdminController.Input i){this.name=i.name().strip();this.annualInterestRate=i.annualInterestRate();this.minAmount=i.minAmount();this.maxAmount=i.maxAmount();this.minTermMonths=i.minTermMonths();this.maxTermMonths=i.maxTermMonths();this.active=i.active();}
    void deactivate(){this.active=false;}
    void validate(BigDecimal amount,int term) {
        if(!active) throw new LoanProblem(409,"LOAN_PRODUCT_UNAVAILABLE","Loan product is unavailable");
        if(amount.compareTo(minAmount)<0 || amount.compareTo(maxAmount)>0) throw new LoanProblem(422,"LOAN_AMOUNT_OUT_OF_RANGE","Amount is outside the product range");
        if(term<minTermMonths || term>maxTermMonths) throw new LoanProblem(422,"LOAN_TERM_OUT_OF_RANGE","Term is outside the product range");
    }
    public UUID getId() { return id; } public String getName() { return name; }
    public BigDecimal getAnnualInterestRate() { return annualInterestRate; }
    public BigDecimal getMinAmount() { return minAmount; } public BigDecimal getMaxAmount() { return maxAmount; }
    public int getMinTermMonths() { return minTermMonths; } public int getMaxTermMonths() { return maxTermMonths; }
    public boolean isActive() { return active; }
}
