package com.minibank.ai;
import java.util.UUID;
public record ConversationRequest(UUID conversationId,String message) {}
