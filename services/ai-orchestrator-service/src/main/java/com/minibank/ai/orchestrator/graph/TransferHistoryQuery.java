package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.util.regex.*;

/** Separates read requests from payment preparation before any mutable draft handling. */
final class TransferHistoryQuery {
    private static final String NOUN="(?:transfer[\\p{L}]*|köçürmə[\\p{L}]*|kocurme[\\p{L}]*)";
    private static final Pattern TRANSFERS=Pattern.compile("(?iuU)\\b"+NOUN+"\\b");
    private static final Pattern READ=Pattern.compile("(?iuU)\\b(?:show|list|last|latest|recent|history|göstər[\\p{L}]*|goster[\\p{L}]*|son|sonuncu|axırıncı|axirinci|tarixçə[\\p{L}]*|tarixce[\\p{L}]*)\\b");
    private static final Pattern COUNT=Pattern.compile("(?iuU)\\b(?:last|latest|recent|son|sonuncu|axırıncı|axirinci)\\s+([+-]?[0-9]+(?:[.,][0-9]+)?)(?![0-9])|(?<![\\w.-])([+-]?[0-9]+(?:[.,][0-9]+)?)\\s+"+NOUN+"\\b");
    private TransferHistoryQuery() {}
    static boolean requested(String message){return TRANSFERS.matcher(message).find()&&READ.matcher(message).find();}
    static boolean azerbaijani(String message){return Pattern.compile("[əğıöüşçƏĞİÖÜŞÇ]|(?iuU:\\b(?:sonuncu|son|axirinci|goster|kocurme[\\p{L}]*)\\b)").matcher(message).find();}
    static int limit(String message){
        var matches=COUNT.matcher(message);Set<Integer> counts=new HashSet<>();
        while(matches.find()){
            try{counts.add(Integer.parseInt(matches.group(1)==null?matches.group(2):matches.group(1)));}
            catch(NumberFormatException invalid){throw new IllegalArgumentException("Transfer limit must be 1–20");}
        }
        if(counts.size()>1)throw new IllegalArgumentException("Specify one transfer limit");
        int limit=counts.isEmpty()?5:counts.iterator().next();
        if(limit<1||limit>20)throw new IllegalArgumentException("Transfer limit must be 1–20");
        return limit;
    }
}
