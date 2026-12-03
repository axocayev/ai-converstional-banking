package com.minibank.ai.orchestrator;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.minibank.ai.ConversationRequest;
import com.minibank.foundation.ApiProblem;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class RequestSafetyTest {
 @Test void rejectsTokensBeforeModelOrDatabaseCalls(){var model=mock(com.minibank.ai.orchestrator.graph.GraphConversationService.class);var health=mock(ModelHealth.class);var jdbc=mock(JdbcTemplate.class);var controller=new AiController(model,health,jdbc,"qwen3:8b");assertEquals("SECRET_IN_MESSAGE",assertThrows(ApiProblem.class,()->controller.chat(new ConversationRequest(null,"Bearer private-token"),null)).code());verifyNoInteractions(model,health,jdbc);}
 @Test void rejectsOversizedMessages(){var controller=new AiController(null,null,null,"qwen3:8b");assertEquals(400,assertThrows(ApiProblem.class,()->controller.chat(new ConversationRequest(null,"x".repeat(4001)),null)).status());}
}
