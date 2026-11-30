package com.minibank.ai.orchestrator.graph;

import java.util.regex.Pattern;

/** Explicit standalone account-history reads take precedence over stale conversation topics. */
final class AccountHistoryQuery {
    private static final String ACCOUNT="(?:account(?:\\s+(?:number|no\\.?))?[- #]*[1-9][0-9]*|hesab[- ]?[1-9][0-9]*|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}|(?:first|second|other|[1-9][0-9]*(?:st|nd|rd|th)) account)";
    private static final Pattern ENGLISH=Pattern.compile("(?iuU)^(?:please\\s+)?(?:(?:show|list|display)(?:\\s+me)?\\s+)?(?:my\\s+)?(?:"+ACCOUNT+"\\s+)?(?:(?:last|latest|recent)\\s+)?(?:[+-]?[0-9]+(?:[.,][0-9]+)?\\s+)?(?:transactions?|transaction history|account history|ledger)(?:\\s+(?:for|from|of|on)\\s+(?:my\\s+)?"+ACCOUNT+")?[.!?]*$");
    private static final Pattern AZERBAIJANI=Pattern.compile("(?iuU)^(?:"+ACCOUNT+"\\s+)?(?:(?:son|sonuncu|axırıncı|axirinci)\\s+)?(?:[+-]?[0-9]+(?:[.,][0-9]+)?\\s+)?(?:əməliyyat[\\p{L}]*|emeliyyat[\\p{L}]*|hesab tarixçəsi|hesab tarixcesi)(?:\\s+(?:göstər|goster))?[.!?]*$");
    static boolean requested(String message){String text=message.strip().replaceFirst("(?iu)^(?:sum|total)(?:\\s+of)?\\s+", "");return ENGLISH.matcher(text).matches()||AZERBAIJANI.matcher(text).matches();}
    private AccountHistoryQuery() {}
}
