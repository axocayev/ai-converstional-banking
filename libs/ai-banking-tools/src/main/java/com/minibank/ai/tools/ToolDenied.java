package com.minibank.ai.tools;
public final class ToolDenied extends RuntimeException {
 private final String code;
 public ToolDenied(String code){super("Banking tool authorization denied");this.code=code;}
 public String code(){return code;}
}
