package com.minibank.ai.orchestrator.graph;

import java.util.regex.Pattern;

/** Conservative sanitization for content before it is written to conversation storage. */
public final class MessageRedactor {
 private static final Pattern BEARER=Pattern.compile("(?i)\\bBearer\\s+[^\\s,;]+"),
  JWT=Pattern.compile("\\beyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\b"),
  CREDENTIAL=Pattern.compile("(?i)\\b(password|passwd|secret|token|cvv|cvc|pin)\\s*[:=]\\s*[^\\s,;]+"),
  LONG_NUMBER=Pattern.compile("(?<!\\d)(?:\\d[ -]?){12,19}(?!\\d)"),
  UUID=Pattern.compile("(?i)\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b");
 private MessageRedactor() {}
 public static String redact(String value){
  if(value==null)return "";
  String text=BEARER.matcher(value).replaceAll("[REDACTED]");
  text=JWT.matcher(text).replaceAll("[REDACTED]");text=CREDENTIAL.matcher(text).replaceAll("$1=[REDACTED]");
  text=UUID.matcher(text).replaceAll("[REDACTED ID]");return LONG_NUMBER.matcher(text).replaceAll("[REDACTED NUMBER]");
 }
}
