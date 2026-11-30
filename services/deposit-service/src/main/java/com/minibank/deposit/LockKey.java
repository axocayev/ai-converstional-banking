package com.minibank.deposit;
import java.nio.*;import java.nio.charset.*;import java.security.*;
public final class LockKey {private LockKey() {} public static long of(String text){try{return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))).getLong();}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}}
