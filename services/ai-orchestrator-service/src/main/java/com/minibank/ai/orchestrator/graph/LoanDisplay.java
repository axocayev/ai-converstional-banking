package com.minibank.ai.orchestrator.graph;

import java.math.*;
import java.util.*;

import com.minibank.ai.BankingContracts.*;

/**
 * Formats trusted tool results without letting a model invent financial values.
 */
final class LoanDisplay {
    private LoanDisplay() {
    }

    static String format(Result<?> result, String message) {
        boolean az = message.toLowerCase(Locale.ROOT).matches("(?s).*[əğıöüşç].*");
        if (result.status() != Status.OK)
            return az ? "Kredit məlumatları hazırda əlçatan deyil." : "Loan information is currently unavailable.";
        if (result.data() instanceof Loans page) {
            if (page.items() == null)
                return az ? "Kredit məlumatları hazırda əlçatan deyil." : "Loan information is currently unavailable.";
            if (page.items().isEmpty()) return az ? "Kreditiniz yoxdur." : "You have no loans.";
            List<String> lines = new ArrayList<>();
            int index = 0;
            for (var loan : page.items()) {
                if (loan.principal() == null || loan.remainingPrincipal() == null || loan.annualInterestRate() == null || loan.status() == null)
                    return az ? "Kredit məlumatları hazırda əlçatan deyil." : "Loan information is currently unavailable.";
                lines.add((az ? "Kredit " : "Loan ") + (++index) + "\n" + (az ? "Əsas məbləğ: " : "Principal: ") + money(loan.principal()) + " AZN\n" + (az ? "Qalıq: " : "Remaining balance: ") + money(loan.remainingPrincipal()) + " AZN\n" + (az ? "İllik faiz: " : "Annual interest rate: ") + loan.annualInterestRate().stripTrailingZeros().toPlainString() + "%\n" + (az ? "Status: " : "Status: ") + loan.status());
            }
            if (page.totalElements() > page.items().size())
                lines.add(az ? "İlk nəticələr göstərilir." : "Showing the first page of results.");
            return String.join("\n\n", lines);
        }
        if (result.data() instanceof List<?> products) {
            if (products.isEmpty())
                return az ? "Aktiv kredit məhsulu yoxdur." : "No active loan products are available.";
            List<String> lines = new ArrayList<>();
            for (Object item : products) {
                if (!(item instanceof LoanProduct p) || p.name() == null || p.annualInterestRate() == null || p.minAmount() == null || p.maxAmount() == null || !"AZN".equals(p.currency()))
                    return az ? "Kredit məlumatları hazırda əlçatan deyil." : "Loan information is currently unavailable.";
                lines.add(p.name() + ": " + p.annualInterestRate().stripTrailingZeros().toPlainString() + "% · " + money(p.minAmount()) + "–" + money(p.maxAmount()) + " AZN · " + p.minTermMonths() + "–" + p.maxTermMonths() + (az ? " ay" : " months"));
            }
            return String.join("\n", lines);
        }
        return az ? "Kredit məlumatları hazırda əlçatan deyil." : "Loan information is currently unavailable.";
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }
}
