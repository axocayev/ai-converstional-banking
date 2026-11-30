package com.minibank.ai;
import java.util.UUID;
public record ConversationResponse(UUID conversationId,String answer,String model,String correlationId,AccountAnswer accountData,TransferAction transferAction,UUID messageId,AnswerVerification verification) {
 public ConversationResponse(UUID conversationId,String answer,String model,String correlationId,AccountAnswer accountData,TransferAction transferAction){this(conversationId,answer,model,correlationId,accountData,transferAction,null,null); }
 public ConversationResponse(UUID conversationId,String answer,String model,String correlationId){this(conversationId,answer,model,correlationId,null,null);}
 public ConversationResponse(UUID conversationId,String answer,String model,String correlationId,AccountAnswer accountData){this(conversationId,answer,model,correlationId,accountData,null);}
}
