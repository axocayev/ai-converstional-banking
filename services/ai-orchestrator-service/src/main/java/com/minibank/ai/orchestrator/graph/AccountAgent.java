package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.math.RoundingMode;
import com.minibank.ai.tools.TransactionSums;

import org.springframework.stereotype.Component;
import com.minibank.ai.AccountAnswer;
import com.minibank.ai.AccountAnswer.*;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.tools.AccountTools;
import tools.jackson.databind.*;

@Component
public class AccountAgent implements SpecialistAgent {
    public record Context(UUID accountId, String query, String language) implements java.io.Serializable {
        public static Context empty() {
            return new Context(null, "BALANCE", "en");
        }
    }

    public record Outcome(AccountAnswer answer, Context context) {
    }

    private final Interpreter interpreter;
    private final ObjectMapper json = new ObjectMapper();

    public AccountAgent(Interpreter interpreter) {
        this.interpreter = interpreter;
    }

    public Intent intent() {
        return Intent.ACCOUNT;
    }

    public String respond(BankingAgentState state) {
        return "Account reads require authenticated banking tools.";
    }

    public Outcome answer(String message, Context previous, AccountTools tools) {
        String lang = previous.language();
        boolean az = lang.equals("az");
        AccountRequest request = AccountRequest.interpret(interpreter, message);
        if (request.query() == AccountRequest.Query.UNSUPPORTED)
            return result("INVALID", az ? "Əməliyyatları tarix və ya kateqoriya üzrə seçə bilmirəm. Son əməliyyatları göstərə və ya əməliyyatları cəmləyə bilərəm." : "I can't filter transactions by date or category. I can list your latest transactions or total them.", List.of(), List.of(), false, new Context(previous.accountId(), previous.query(), lang));
        // A follow-up that only picks an account repeats the last read; after a list, that means its balance.
        String query = request.query() != AccountRequest.Query.SAME ? request.query().name() : previous.query().equals("LIST") ? "BALANCE" : previous.query();
        Context current = new Context(previous.accountId(), query, lang);
        try {
            JsonNode inventory = json.valueToTree(tools.getMyAccounts());
            if (!ok(inventory)) return problem(inventory, current, az);
            if (!inventory.path("data").isArray()) return unavailable(current, az);
            List<Balance> accounts = new ArrayList<>();
            for (var item : inventory.path("data")) accounts.add(json.treeToValue(item, Balance.class));
            if (accounts.stream().anyMatch(a -> !valid(a))) return unavailable(current, az);
            if (accounts.isEmpty())
                return result("EMPTY", az ? "Cari hesabınız yoxdur." : "You have no current accounts.", List.of(), List.of(), false, new Context(null, query, lang));
            accounts.sort(Comparator.comparing(a -> a.accountId().toString()));
            var summaries = summaries(accounts);
            // A new total that names no account covers all of them, not the one used before.
            boolean all = request.query() == AccountRequest.Query.SUM && request.account().isEmpty() && accounts.size() > 1;
            List<UUID> ids = accounts.stream().map(Balance::accountId).toList();
            if (request.account().length() == 36 && !ids.contains(uuid(request.account()))) return notFound(current, az);
            UUID selected = all ? ids.getFirst() : select(request.account(), accounts, previous.accountId());
            if (query.equals("LIST"))
                return result("OK", summaries.stream().map(a -> line(a, az)).collect(java.util.stream.Collectors.joining("\n")), summaries, List.of(), false, current);
            if (selected == null)
                return result("SELECTION_REQUIRED", (az ? "Hansı hesab? " : "Which account? ") + summaries.stream().map(a -> a.accountRef() + " (" + a.maskedAccountNumber() + ")").collect(java.util.stream.Collectors.joining(", ")), summaries, List.of(), true, current);
            if (request.limit() != null && (request.limit() < 1 || request.limit() > 20))
                return result("INVALID", az ? "Əməliyyat sayı 1–20 olmalıdır." : "Transaction limit must be 1–20.", List.of(), List.of(), false, current);
            if (query.equals("SUM")) {
                // Zero totals every transaction.
                int count = request.limit() == null ? 0 : request.limit();
                List<String> totals = new ArrayList<>();
                // Any failed account fails the whole answer, so a partial set of totals is never shown.
                for (UUID target : all ? ids : List.of(selected)) {
                    // Include all ledger dates when asking for the latest N, rather than guessing a recent window.
                    JsonNode output = json.valueToTree(tools.sumTransactions(target, "BOTH", "TOTAL", "0001-01-01", "9999-12-31", "UTC", count));
                    if (!ok(output)) return problem(output, current, az);
                    int position = ids.indexOf(target);
                    var sum = json.treeToValue(output.path("data"), TransactionSums.Summary.class);
                    if (sum == null || !target.equals(sum.accountId()) || sum.totals() == null)
                        return unavailable(current, az);
                    totals.add(ref(position) + " (" + summaries.get(position).maskedAccountNumber() + ")");
                    for (var total : sum.totals()) totals.add(line(total, count == 0, az));
                }
                return result("OK", String.join("\n", totals), all ? List.of() : List.of(summaries.get(ids.indexOf(selected))),
                        List.of(), false, all ? current : new Context(selected, query, lang));
            }
            int index = ids.indexOf(selected);
            String ref = ref(index);
            int limit = request.limit() == null ? 5 : request.limit();
            JsonNode output = json.valueToTree(switch (query) {
                case "TRANSACTIONS" -> tools.getRecentTransactions(selected, limit);
                case "DETAILS" -> tools.getAccountDetails(selected);
                default -> tools.getAccountBalance(selected);
            });
            if (!ok(output)) return problem(output, current, az);
            var next = new Context(selected, query, lang);
            if (query.equals("TRANSACTIONS")) {
                var page = json.treeToValue(output.path("data"), Transactions.class);
                if (page == null || page.items() == null) return unavailable(current, az);
                List<TransactionSummary> rows = new ArrayList<>();
                for (var tx : page.items().stream().limit(limit).toList()) {
                    if (tx.amount() == null || tx.bookingTime() == null || tx.currency() == null || tx.direction() == null)
                        return unavailable(current, az);
                    rows.add(new TransactionSummary(ref, tx.direction(), money(tx.amount()), tx.currency(), tx.bookingTime()));
                }
                String display = rows.isEmpty() ? (az ? "Əməliyyat tapılmadı." : "No transactions found.") : rows.stream().map(t -> t.direction() + " " + t.amount() + " " + t.currency() + " · " + t.bookingTime()).collect(java.util.stream.Collectors.joining("\n"));
                return result("OK", ref + " (" + summaries.get(index).maskedAccountNumber() + ")\n" + display, List.of(summaries.get(index)), rows, false, next);
            }
            var balance = json.treeToValue(output.path("data"), Balance.class);
            if (!valid(balance) || !selected.equals(balance.accountId())) return unavailable(current, az);
            var summary = summary(balance, index);
            return result("OK", line(summary, az), List.of(summary), List.of(), false, next);
        } catch (RuntimeException unavailable) {
            return unavailable(current, az);
        }
    }

    private static boolean ok(JsonNode node) {
        return "OK".equals(node.path("status").asText());
    }

    private Outcome problem(JsonNode node, Context context, boolean az) {
        String status = node.path("status").asText();
        return switch (status) {
            case "DENIED" ->
                result("DENIED", az ? "Hesaba girişə icazə yoxdur." : "Account access denied.", List.of(), List.of(), false, context);
            case "NOT_FOUND" -> notFound(context, az);
            case "INVALID" ->
                result("INVALID", az ? "Sorğu etibarsızdır." : "Invalid account request.", List.of(), List.of(), false, context);
            default -> unavailable(context, az);
        };
    }

    private static Outcome notFound(Context c, boolean az) {
        return result("NOT_FOUND", az ? "Hesab tapılmadı və ya girişə icazə yoxdur." : "Account not found or access is not allowed.", List.of(), List.of(), false, c);
    }

    private Outcome unavailable(Context c, boolean az) {
        return result("UNAVAILABLE", az ? "Hesab xidməti hazırda əlçatan deyil. Yenidən cəhd edin." : "Account service is unavailable. Please try again.", List.of(), List.of(), false, c);
    }

    private static Outcome result(String status, String text, List<AccountSummary> accounts, List<TransactionSummary> tx, boolean selection, Context context) {
        return new Outcome(new AccountAnswer(status, text, accounts, tx, selection), context);
    }

    private static boolean valid(Balance b) {
        return b != null && b.accountId() != null && b.availableBalance() != null && b.currency() != null && b.status() != null;
    }

    private static String money(java.math.BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static String ref(int i) {
        return "account-" + (i + 1);
    }

    private static AccountSummary summary(Balance a, int i) {
        String mask = a.maskedAccountNumber();
        if (mask == null || !mask.matches("\\*{4}( [A-Za-z0-9]{4})?")) mask = "****";
        return new AccountSummary(ref(i), mask, money(a.availableBalance()), a.currency(), a.status());
    }

    private static List<AccountSummary> summaries(List<Balance> accounts) {
        List<AccountSummary> rows = new ArrayList<>();
        for (int i = 0; i < accounts.size(); i++) rows.add(summary(accounts.get(i), i));
        return List.copyOf(rows);
    }

    private static String line(AccountSummary a, boolean az) {
        return a.accountRef() + " (" + a.maskedAccountNumber() + "): " + a.balance() + " " + a.currency() + " · " + a.status();
    }

    private static String line(TransactionSums.Total t, boolean every, boolean az) {
        return az ? (every ? "Bütün əməliyyatlar (" + t.count() + ")" : "Son " + t.count() + " əməliyyat") + ": mədaxil " + money(t.credit()) + " " + t.currency() +
                "; məxaric " + money(t.debit()) + " " + t.currency() + "; fərq " + money(t.net()) + " " + t.currency()
                : (every ? "All transactions (" + t.count() + ")" : "Last " + t.count() + " transactions") + ": CREDIT " + money(t.credit()) + " " + t.currency() +
                "; DEBIT " + money(t.debit()) + " " + t.currency() + "; net " + money(t.net()) + " " + t.currency();
    }

    private static UUID uuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    /** Matches the reference against owned accounts only; an unclear reference selects nothing. */
    private static UUID select(String reference, List<Balance> accounts, UUID previous) {
        var remembered = accounts.stream().map(Balance::accountId).filter(id -> id.equals(previous)).findFirst().orElse(null);
        if (reference.isEmpty() || reference.equals("CURRENT"))
            return accounts.size() == 1 ? accounts.getFirst().accountId() : remembered;
        var matches = new ArrayList<UUID>();
        for (int i = 0; i < accounts.size(); i++) {
            var account = accounts.get(i);
            String mask = Objects.toString(account.maskedAccountNumber(), "");
            if (reference.equals("OTHER") ? remembered != null && !account.accountId().equals(previous)
                    : reference.equals(ref(i)) || account.accountId().equals(uuid(reference)) || reference.length() == 4 && mask.endsWith(reference))
                matches.add(account.accountId());
        }
        return matches.size() == 1 ? matches.getFirst() : null;
    }
}
