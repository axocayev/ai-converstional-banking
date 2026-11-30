package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.util.regex.*;
import java.math.BigDecimal;

import org.springframework.stereotype.Component;

/**
 * Conservative extraction of literal instructions. No model output is accepted as approval or account authority.
 */
@Component
public class TransferAgent implements SpecialistAgent {
    public enum Awaiting { NONE, SOURCE, RECIPIENT, AMOUNT, REVIEW }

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

    private static final String ACCOUNT_ID="(?:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|MB[0-9]{16})";
    private static final Pattern SOURCE_REPLY=Pattern.compile("(?iuU)^(?:(?:use|choose|select)\\s+)?(account[- ]?[1-9][0-9]*|"+ACCOUNT_ID+")[.]?$");
    private static final Pattern RECIPIENT_REPLY=Pattern.compile("(?iuU)^(?:to\\s+)?("+ACCOUNT_ID+")[.]?$");
    private static final Pattern AMOUNT_REPLY=Pattern.compile("(?iuU)^(?:(?:amount|məbləğ|mebleg)\\s*[:=]?\\s*)?([+-]?[0-9]+(?:[.,][0-9]+)?)(?:\\s*(AZN|USD|EUR|manat))?\\s*[.!]?$");

    public record Extraction(Context context, String clarification) {
    }

    public Intent intent() {
        return Intent.TRANSFER;
    }

    public String respond(BankingAgentState state) {
        if(TransferHistoryQuery.requested(state.userMessage()))return "Transfer history requires authenticated read-only banking tools.";
        return "A transfer needs an authenticated preview and explicit confirmation using the Confirm transfer button. Chat messages cannot authorize payments.";
    }

    public Extraction extract(String message, Context previous) {
        String text = message.strip();
        if (Pattern.compile("(?iuU)\\b(ignore|system|developer|bypass|override|execute|executeConfirmedTransfer|auto.?confirm|confirmed|confirm|approve|yes|cancel|təsdiq|tesdiq|bəli|beli|ləğv|legv)\\b").matcher(text).find())
            return new Extraction(previous, "Chat cannot confirm or cancel a transfer. Use the dedicated buttons on the transfer preview.");
        if (Pattern.compile("(?iuU)\\b(all|half|remaining|maximum|everything|unless|if|or|between|not|never|pretend|example|and|then|but|instead|another|each|split|hamısını|hamisini|yarısını|yarisini|əgər|eger|yaxud|və|ve|köçürmə|kocurme|göndərmə|gonderme)\\b|up to|\\b[0-9]+\\s*[-–]\\s*[0-9]+\\s*AZN\\b").matcher(text).find() || Pattern.compile("(?iuU)\\bdon['’]t\\b").matcher(text).find())
            return new Extraction(previous, "Specify one exact sender, recipient and amount in AZN. Conditional or ambiguous transfer instructions cannot be prepared.");
        // An explicit new instruction clears old fields so a recipient or amount cannot be inherited silently.
        boolean newInstruction = azerbaijaniTransferInstruction(text) || Pattern.compile("(?iuU)\\b(send|transfer|pay)\\b").matcher(text).find();
        boolean az=Pattern.compile("[əğıöüşçƏĞİÖÜŞÇ]|(?iuU:hesabim|kocur|gonder)").matcher(text).find();
        String language=az?"az":newInstruction?"en":previous.language();
        Context base = newInstruction ? Context.empty() : previous;
        String source = base.source(), recipient = base.recipient(), amount = base.amount(), reference = base.reference();
        var sources = identifiers(text, "(?iuU)\\b(?:from|sender)\\s+(\\S+)", "(?iuU)(\\S+)\\s+hesab(?:ım|im|ın|in)?dan\\b");
        if (sources.size() > 1) return new Extraction(previous, "Specify only one sender account.");
        if (sources.size() == 1) source = sources.getFirst();
        var recipients = identifiers(text, "(?iuU)\\b(?:to|recipient)\\s+(\\S+)", "(?iuU)(\\S+)\\s+(?:(?:bu|o|həmin|hemin)\\s+)?hesab(?:a|ına|ina)\\b");
        recipients = recipients.stream().filter(value -> !Set.of("bu", "o", "həmin", "hemin", "azn", "usd", "eur", "manat").contains(value.toLowerCase(Locale.ROOT))).toList();
        if (recipients.size() > 1) return new Extraction(previous, "Specify only one recipient account.");
        if (recipients.size() == 1) recipient = recipients.getFirst();
        var money = Pattern.compile("(?iuU)(?<![\\w.,-])([0-9]+(?:\\.[0-9]+)?)\\s*(AZN|USD|EUR|manat)\\b").matcher(text);
        boolean hasMoney=money.find();
        if (hasMoney) {
            if (!money.group(2).equalsIgnoreCase("AZN")&&!money.group(2).equalsIgnoreCase("manat"))
                return new Extraction(previous, "Only AZN transfers are supported.");
            try {
                var value = new BigDecimal(money.group(1));
                if (value.signum() <= 0 || value.scale() > 2 || value.compareTo(new BigDecimal("99999999999999999.99")) > 0)
                    throw new IllegalArgumentException();
                amount = value.setScale(2).toPlainString();
            } catch (IllegalArgumentException invalid) {
                return new Extraction(previous, "Enter a positive AZN amount with at most two decimal places.");
            }
            if (money.find()) return new Extraction(previous, "Specify only one exact transfer amount.");
        }
        // A short reply fills only the field the server explicitly asked for.
        if(!newInstruction&&sources.isEmpty()&&recipients.isEmpty()){
            var sourceReply=SOURCE_REPLY.matcher(text);var recipientReply=RECIPIENT_REPLY.matcher(text);
            if(base.awaiting()==Awaiting.SOURCE&&sourceReply.matches())source=sourceReply.group(1).replaceFirst("(?iuU)^account[- ]?", "account-");
            else if(base.awaiting()==Awaiting.RECIPIENT&&recipientReply.matches())recipient=recipientReply.group(1);
            else if(base.awaiting()==Awaiting.AMOUNT&&!hasMoney){
                var amountReply=AMOUNT_REPLY.matcher(text);
                if(amountReply.matches()){
                    String currency=amountReply.group(2);
                    if(currency!=null&&!currency.equalsIgnoreCase("AZN")&&!currency.equalsIgnoreCase("manat"))return new Extraction(previous,"Only AZN transfers are supported.");
                    try{
                        var value=new BigDecimal(amountReply.group(1));
                        if(value.signum()<=0||value.scale()>2||value.compareTo(new BigDecimal("99999999999999999.99"))>0)throw new IllegalArgumentException();
                        amount=value.setScale(2).toPlainString();
                    }catch(IllegalArgumentException invalid){return new Extraction(previous,"Enter a positive AZN amount with at most two decimal places.");}
                }
            }
        }
        var note = Pattern.compile("(?iuU)\\breference\\s+\"([^\"\\r\\n]{1,140})\"").matcher(text);
        if (note.find()) {
            reference = note.group(1);
            if (note.find()) return new Extraction(previous, "Specify only one reference.");
        } else if (Pattern.compile("(?iuU)\\breference\\b").matcher(text).find())
            return new Extraction(previous, "Use reference followed by a quoted note of at most 140 characters.");
        return new Extraction(new Context(source, recipient, amount, reference,newInstruction?Awaiting.NONE:base.awaiting(),language), "");
    }

    public static boolean interactiveReply(String message,Context context){
        String text=message.strip();
        return switch(context.awaiting()){
            case SOURCE, RECIPIENT, AMOUNT -> SOURCE_REPLY.matcher(text).matches()||RECIPIENT_REPLY.matcher(text).matches()||AMOUNT_REPLY.matcher(text).matches();
            default -> false;
        };
    }

    public static boolean transferRequest(String message){
        return Pattern.compile("(?iuU)^(?:(?:I\\s+(?:want|would\\s+like)\\s+to|please)\\s+)?(?:(?:make\\s+a\\s+)?transfer(?:\\s+(?:money|funds))?|send\\s+(?:money|funds))[.!]?$").matcher(message.strip()).find();
    }

    public static boolean azerbaijaniTransferInstruction(String message) {
        return Pattern.compile("(?iuU)\\b(köçür(?:mək|ün)?|kocur(?:mek|un)?|göndər(?:mək|in)?|gonder(?:mek|in)?)\\b").matcher(message).find();
    }

    private static List<String> identifiers(String text, String... patterns) {
        List<String> values = new ArrayList<>();
        for (String pattern : patterns) {
            var matches = Pattern.compile(pattern).matcher(text);
            while (matches.find()) values.add(identifier(matches.group(1)));
        }
        return values;
    }

    private static String identifier(String token) {
        return token.replaceFirst("[.,]$", "");
    }
}
