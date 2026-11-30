package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.util.regex.*;
import java.math.RoundingMode;
import com.minibank.ai.tools.TransactionSums;

import org.springframework.stereotype.Component;
import dev.langchain4j.model.chat.ChatModel;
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

    private final AccountToolInvoker invoker;
    private final ObjectMapper json = new ObjectMapper();

    public AccountAgent() {
        this.invoker = new AccountToolInvoker(null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AccountAgent(ChatModel model) {
        this.invoker = new AccountToolInvoker(model);
    }

    public Intent intent() {
        return Intent.ACCOUNT;
    }

    public String respond(BankingAgentState state) {
        return "Account reads require authenticated banking tools.";
    }

    public Outcome answer(String message, Context previous, AccountTools tools) {
        String text = message.toLowerCase(Locale.ROOT);
        String lang = language(text, previous.language());
        boolean az = lang.equals("az");
        String query = previous.query();
        if (AccountHistoryQuery.requested(message) || Pattern.compile("transaction|history|ledger|əməliyyat|emeliyyat|çıxarış|cixaris").matcher(text).find())
            query = "TRANSACTIONS";
        else if (Pattern.compile("details|detail|məlumat|melumat").matcher(text).find()) query = "DETAILS";
        else if (Pattern.compile("balance|balans|qalıq|qaliq").matcher(text).find()) query = "BALANCE";
        else if (Pattern.compile("show my accounts|list.*accounts|hesablarım|hesablarim|all.*accounts|bütün hesab|butun hesab").matcher(text).find())
            query = "LIST";
        if (query.equals("LIST") && !Pattern.compile("show my accounts|list.*accounts|hesablarım|hesablarim|all.*accounts|bütün hesab|butun hesab").matcher(text).find())
            query = "BALANCE";
        if (query.equals("TRANSACTIONS") && Pattern.compile("(?iu)\\b(sum|total)\\b").matcher(text).find())
            query = "SUM";
        Context current = new Context(previous.accountId(), query, lang);
        try {
            var inventory = invoker.invoke(tools, "getMyAccounts", Map.of());
            if (!ok(inventory)) return problem(inventory, current, az);
            if (!inventory.path("data").isArray()) return unavailable(current, az);
            List<Balance> accounts = new ArrayList<>();
            for (var item : inventory.path("data")) accounts.add(json.treeToValue(item, Balance.class));
            if (accounts.stream().anyMatch(a -> !valid(a))) return unavailable(current, az);
            if (accounts.isEmpty())
                return result("EMPTY", az ? "Cari hesabınız yoxdur." : "You have no current accounts.", List.of(), List.of(), false, new Context(null, query, lang));
            accounts.sort(Comparator.comparing(a -> a.accountId().toString()));
            var summaries = summaries(accounts);
            boolean newSum = query.equals("SUM") && Pattern.compile("(?iu)\\b(sum|total)\\b").matcher(text).find();
            boolean relativeAccount = Pattern.compile("(?iu)\\b(other|this|same|selected)\\b|digər|diger|başqa|basqa").matcher(text).find();
            // A fresh aggregate must not silently inherit a different request's account.
            UUID selected = select(text, accounts, newSum && !relativeAccount ? null : previous.accountId());
            if (query.equals("LIST"))
                return result("OK", summaries.stream().map(a -> line(a, az)).collect(java.util.stream.Collectors.joining("\n")), summaries, List.of(), false, current);
            if (selected == null)
                return result("SELECTION_REQUIRED", (az ? "Hansı hesab? " : "Which account? ") + summaries.stream().map(a -> a.accountRef() + " (" + a.maskedAccountNumber() + ")").collect(java.util.stream.Collectors.joining(", ")), summaries, List.of(), true, current);
            // Unknown explicit UUIDs are sent only to the ownership-enforcing account read, never trusted as identity.
            int index = -1;
            for (int i = 0; i < accounts.size(); i++) if (accounts.get(i).accountId().equals(selected)) index = i;
            String ref = index < 0 ? "account" : ref(index);
            String method = query.equals("TRANSACTIONS") ? "getRecentTransactions" : query.equals("DETAILS") ? "getAccountDetails" : "getAccountBalance";
            int limit = 5;
            var numbers = Pattern.compile("(?:last|recent|son)\\s+(\\d+)|(\\d+)\\s*(?:transactions|əməliyyat|emeliyyat)").matcher(text);
            if (numbers.find()) {
                String n = numbers.group(1) == null ? numbers.group(2) : numbers.group(1);
                try {
                    limit = Integer.parseInt(n);
                } catch (NumberFormatException e) {
                    limit = 0;
                }
            }
            if (limit < 1 || limit > 20)
                return result("INVALID", az ? "Əməliyyat sayı 1–20 olmalıdır." : "Transaction limit must be 1–20.", List.of(), List.of(), false, current);
            Map<String, Object> args = query.equals("TRANSACTIONS") ? Map.of("accountId", selected.toString(), "limit", limit) : Map.of("accountId", selected.toString());
            if (query.equals("SUM")) {
                // Include all ledger dates when asking for the latest N, rather than guessing a recent window.
                method = "sumTransactions";
                args = Map.of("accountId", selected.toString(), "direction", "BOTH", "period", "TOTAL",
                        "fromDate", "0001-01-01", "toDate", "9999-12-31", "timeZone", "UTC", "limit", limit);
            }
            var output = invoker.invoke(tools, method, args);
            if (!ok(output)) return problem(output, current, az);
            // Inventory and target read must agree. Never display a resource that is absent from the owned inventory.
            if (index < 0)
                return result("NOT_FOUND", az ? "Hesab tapılmadı və ya girişə icazə yoxdur." : "Account not found or access is not allowed.", List.of(), List.of(), false, current);
            var next = new Context(selected, query, lang);
            if (query.equals("SUM")) {
                var sum = json.treeToValue(output.path("data"), TransactionSums.Summary.class);
                if (sum == null || !selected.equals(sum.accountId()) || sum.totals() == null)
                    return unavailable(current, az);
                String display = sum.totals().stream().map(t ->
                        "Last " + t.count() + " transactions: CREDIT " + money(t.credit()) + " " + t.currency() +
                        "; DEBIT " + money(t.debit()) + " " + t.currency() + "; net " + money(t.net()) + " " + t.currency())
                        .collect(java.util.stream.Collectors.joining("\n"));
                return result("OK", ref + " (" + summaries.get(index).maskedAccountNumber() + ")\n" + display,
                        List.of(summaries.get(index)), List.of(), false, next);
            }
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
            case "NOT_FOUND" ->
                result("NOT_FOUND", az ? "Hesab tapılmadı və ya girişə icazə yoxdur." : "Account not found or access is not allowed.", List.of(), List.of(), false, context);
            case "INVALID" ->
                result("INVALID", az ? "Sorğu etibarsızdır." : "Invalid account request.", List.of(), List.of(), false, context);
            default -> unavailable(context, az);
        };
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

    private static String language(String text, String fallback) {
        if (Pattern.compile("[əğıöüşç]|hesab|balans|qaliq|emeliyyat|diger|birinci|ikinci").matcher(text).find())
            return "az";
        if (Pattern.compile("account|balance|transaction|other|show|last").matcher(text).find()) return "en";
        return fallback;
    }

    private static UUID select(String text, List<Balance> accounts, UUID previous) {
        var uuid = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").matcher(text);
        if (uuid.find()) return UUID.fromString(uuid.group());
        if (Pattern.compile("other|digər|diger|başqa|basqa").matcher(text).find()) {
            var alternatives = accounts.stream().filter(a -> !a.accountId().equals(previous)).toList();
            return previous != null && alternatives.size() == 1 ? alternatives.getFirst().accountId() : null;
        }
        Integer ordinal = null;
        var numbered = Pattern.compile("(?:account|hesab)(?:\\s+(?:number|no\\.?))?[- #]*(\\d+)|hesab[- ]?(\\d+)|(\\d+)(?:st|nd|rd|th)?[-.]?\\s*(?:account|hesab)").matcher(text);
        if (numbered.find()) try {
            ordinal = Integer.parseInt(numbered.group(1) != null ? numbered.group(1) : numbered.group(2) != null ? numbered.group(2) : numbered.group(3));
        } catch (NumberFormatException e) {
            return null;
        }
        if (text.matches("(?s).*\\b(first|birinci)\\b.*")) ordinal = 1;
        if (text.matches("(?s).*\\b(second|ikinci)\\b.*")) ordinal = 2;
        if (ordinal != null)
            return ordinal >= 1 && ordinal <= accounts.size() ? accounts.get(ordinal - 1).accountId() : null;
        var suffix = Pattern.compile("(?:ending|sonu|\\*{4})\\s*(?:in\\s*)?([a-z0-9]{4})(?![a-z0-9])").matcher(text);
        if (suffix.find()) {
            String last = suffix.group(1);
            var matching = accounts.stream().filter(a -> a.maskedAccountNumber() != null && a.maskedAccountNumber().toLowerCase(Locale.ROOT).endsWith(last)).toList();
            return matching.size() == 1 ? matching.getFirst().accountId() : null;
        }
        if (Pattern.compile("(?iu)\\b(?:account|hesab)\\s+(?:number|no\\.?|#)|\\b(?:third|fourth|fifth)\\s+account").matcher(text).find()) return null;
        if (accounts.size() == 1) return accounts.getFirst().accountId();
        return accounts.stream().anyMatch(a -> a.accountId().equals(previous)) ? previous : null;
    }
}
