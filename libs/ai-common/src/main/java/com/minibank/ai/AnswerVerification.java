package com.minibank.ai;
import java.util.UUID;
/** Content-free verification evidence; never grants access or financial authority. */
public record AnswerVerification(String status,String code,int attempts,UUID documentId,Integer documentVersion,Integer page,String clause,String evidenceChecksum) implements java.io.Serializable {}
