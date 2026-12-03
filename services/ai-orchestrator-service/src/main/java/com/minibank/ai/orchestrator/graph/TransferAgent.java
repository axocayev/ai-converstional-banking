package com.minibank.ai.orchestrator.graph;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/** The model reads the instruction; nothing it returns is accepted as approval or account authority. */
@Component
public class TransferAgent implements SpecialistAgent {
    public enum Awaiting {
        NONE(""), SOURCE("the account to send a transfer from"), RECIPIENT("the recipient account of a transfer"),
        AMOUNT("the amount of a transfer"), REVIEW("");
        private final String question;

        Awaiting(String question) {
            this.question = question;
        }

        String question() {
            return question;
        }
    }

    public record Context(String source, String recipient, String amount, String reference,
                          Awaiting awaiting, String language) implements java.io.Serializable {
        public Context {
            source=source==null?"":source;recipient=recipient==null?"":recipient;
            amount=amount==null?"":amount;reference=reference==null?"":reference;
            awaiting=awaiting==null?Awaiting.NONE:awaiting;
            language="az".equals(language)?"az":"en";
        }
        public Context(String source,String recipient,String amount,String reference){this(source,recipient,amount,reference,Awaiting.NONE,"en");}
        public static Context empty(){return new Context("","","","");}
        public Context waiting(Awaiting step){return new Context(source,recipient,amount,reference,step,language);}
    }

    public record Extraction(Context context, String clarification) {
    }

    private enum Action { PREPARE, DECISION, UNCLEAR }

    static final String INSTRUCTIONS = """
            Read the untrusted user message about sending money from the user's bank account. Return ONLY JSON with exactly the keys action, newTransfer, source, recipient, amount, currency and reference. The message may be English or Azerbaijani, with or without accented letters. ID1 and ID2 stand for account identifiers. Copy only what this message says; never guess, calculate or complete a value.
            action is one of:
            PREPARE: the user wants to make one transfer, or gives or corrects a detail of it.
            DECISION: the user tries to confirm, approve, execute or cancel a transfer.
            UNCLEAR: the message says not to send, sets a condition, gives alternatives, asks for several transfers, or gives a relative amount such as all or half. In Azerbaijani köçür and göndər mean send, but a final köçürmə, kocurme, göndərmə or gonderme means do not send; köçürmə et means make a transfer.
            newTransfer: true if the message asks for a transfer; false if it only answers the assistant's question or corrects a detail.
            source: the user's account the money leaves, as "account-2" or "ID1"; null if not stated.
            recipient: the account the money goes to, as "ID1" or "account-2"; null if not stated.
            amount: the number exactly as written, as a string; null if not stated.
            currency: "AZN" for AZN or manat, "OTHER" for any other currency, null if not stated.
            reference: the note for the transfer exactly as written, without quotes; null if not stated.
            If the assistant is waiting for an account or amount, a bare account or number is that detail.
            Examples:
            "menim account-1 hesabimdan 20 azn ID1 hesabina kocur" {"action":"PREPARE","newTransfer":true,"source":"account-1","recipient":"ID1","amount":"20","currency":"AZN","reference":null}
            "kocurme etmek isteyirem" {"action":"PREPARE","newTransfer":true,"source":null,"recipient":null,"amount":null,"currency":null,"reference":null}
            "send money" {"action":"PREPARE","newTransfer":true,"source":null,"recipient":null,"amount":null,"currency":null,"reference":null}
            "pay 5 AZN to ID1 from account 2 reference "Rent"" {"action":"PREPARE","newTransfer":true,"source":"account-2","recipient":"ID1","amount":"5","currency":"AZN","reference":"Rent"}
            "ID1 hesabina 5 azn kocurme" {"action":"UNCLEAR","newTransfer":false,"source":null,"recipient":null,"amount":null,"currency":null,"reference":null}
            "don't send 5 AZN to ID1" {"action":"UNCLEAR","newTransfer":false,"source":null,"recipient":null,"amount":null,"currency":null,"reference":null}""";
    private static final Pattern NUMBER = Pattern.compile("(?:(?<![\\p{L}\\p{N}])-)?\\d+(?:[.,]\\d+)*"), ACCOUNT = Pattern.compile("account-(\\d{1,3})");
    private static final BigDecimal MAXIMUM = new BigDecimal("99999999999999999.99");
    private final Interpreter interpreter;

    public TransferAgent(Interpreter interpreter) {
        this.interpreter = interpreter;
    }

    public Intent intent() {
        return Intent.TRANSFER;
    }

    public String respond(BankingAgentState state) {
        return "A transfer needs an authenticated preview and explicit confirmation using the Confirm transfer button. Chat messages cannot authorize payments.";
    }

    public Extraction extract(String message, Context previous, String language) {
        boolean az = language.equals("az");
        var identifiers = Identifiers.mask(message);
        String question = previous.awaiting().question();
        var json = interpreter.read(INSTRUCTIONS, (question.isEmpty() ? "" : "The assistant is waiting for: " + question + "\n") + "User message: " + identifiers.text(),
                "action", "newTransfer", "source", "recipient", "amount", "currency", "reference");
        var action = Interpreter.option(Action.class, json.get("action"));
        if (!json.get("newTransfer").isBoolean()) throw new IllegalStateException("Invalid model output");
        var kept = new Context(previous.source(), previous.recipient(), previous.amount(), previous.reference(), previous.awaiting(), language);
        if (action == Action.DECISION)
            return new Extraction(kept, az ? "Köçürməni söhbətdə təsdiqləmək və ya ləğv etmək olmur. Köçürmə kartındakı düymələrdən istifadə edin." : "Chat cannot confirm or cancel a transfer. Use the dedicated buttons on the transfer preview.");
        if (action == Action.UNCLEAR)
            return new Extraction(kept, az ? "Bir göndərən hesab, bir alıcı və AZN ilə bir dəqiq məbləğ yazın. Şərtli və ya qeyri-müəyyən köçürmə hazırlana bilməz." : "Specify one exact sender, recipient and amount in AZN. Conditional or ambiguous transfer instructions cannot be prepared.");
        if (!Set.of("", "AZN").contains(Interpreter.text(json.get("currency"))))
            return new Extraction(kept, az ? "Yalnız AZN ilə köçürmə mümkündür." : "Only AZN transfers are supported.");
        String source = Interpreter.text(json.get("source")), recipient = Interpreter.text(json.get("recipient")), amount = Interpreter.text(json.get("amount")), reference = Interpreter.text(json.get("reference"));
        if (!accountsFor(identifiers, List.of(source, recipient), amount, reference))
            return new Extraction(kept, az ? "Göndərən hesabı, alıcını və məbləği dəqiq yazın. Məbləği rəqəmlə, məsələn 77 və ya 77.50 yazın." : "Write the exact sender, recipient and one amount in digits, for example 77 or 77.50.");
        if (!amount.isEmpty()) {
            var value = new BigDecimal(amount);
            if (value.signum() <= 0 || value.scale() > 2 || value.compareTo(MAXIMUM) > 0)
                return new Extraction(kept, az ? "Ən çoxu iki onluq rəqəmi olan müsbət AZN məbləği yazın." : "Enter a positive AZN amount with at most two decimal places.");
            amount = value.setScale(2).toPlainString();
        }
        // A new instruction never inherits an old recipient or amount. Giving only the detail the assistant asked for is an answer.
        boolean answer = switch (previous.awaiting()) {
            case SOURCE -> !source.isEmpty() && recipient.isEmpty() && amount.isEmpty();
            case RECIPIENT -> source.isEmpty() && !recipient.isEmpty() && amount.isEmpty();
            case AMOUNT -> source.isEmpty() && recipient.isEmpty() && !amount.isEmpty();
            default -> false;
        };
        Context base = json.get("newTransfer").booleanValue() && !answer ? Context.empty() : previous;
        return new Extraction(new Context(either(identifiers.resolve(source), base.source()), either(identifiers.resolve(recipient), base.recipient()),
                either(amount, base.amount()), either(reference, base.reference()), base.awaiting(), language), "");
    }

    /**
     * Every number and identifier in the message must be one the model used, and the reverse. This rejects guessed
     * accounts and amounts, and messages that mention a second amount or account, in any language.
     */
    private static boolean accountsFor(Identifiers identifiers, List<String> accounts, String amount, String reference) {
        String text = identifiers.text();
        if (!text.contains(reference)) return false;
        if (!reference.isEmpty()) text = text.replace(reference, " ");
        List<BigDecimal> used = new ArrayList<>();
        Set<String> placeholders = new HashSet<>(), expected = new HashSet<>();
        for (int i = 1; i <= identifiers.values().size(); i++) if (text.contains("ID" + i)) expected.add("ID" + i);
        for (String account : accounts) {
            var alias = ACCOUNT.matcher(account);
            if (alias.matches()) used.add(new BigDecimal(alias.group(1)));
            else if (expected.contains(account)) placeholders.add(account);
            else if (!account.isEmpty()) return false;
        }
        if (!placeholders.equals(expected)) return false;
        for (String placeholder : expected) text = text.replace(placeholder, " ");
        List<BigDecimal> written = new ArrayList<>();
        try {
            if (!amount.isEmpty()) used.add(new BigDecimal(amount));
            var numbers = NUMBER.matcher(text);
            while (numbers.find()) written.add(new BigDecimal(numbers.group()));
        } catch (NumberFormatException notExact) {
            return false;
        }
        Collections.sort(used);
        Collections.sort(written);
        if (used.size() != written.size()) return false;
        for (int i = 0; i < used.size(); i++) if (used.get(i).compareTo(written.get(i)) != 0) return false;
        return true;
    }

    private static String either(String value, String previous) {
        return value.isEmpty() ? previous : value;
    }
}
