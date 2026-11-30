package com.minibank.ai.orchestrator;

import java.util.concurrent.*;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.data.message.AiMessage;
import com.minibank.foundation.ApiProblem;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ConcurrencyTest {
    @Test
    void rejectsExcessRequestsAndReleasesCapacity() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        ChatModel model = new ChatModel() {
            public ChatResponse doChat(ChatRequest request) {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                }
                return ChatResponse.builder().aiMessage(AiMessage.from("Demo answer")).build();
            }
        };
        var service = new ConversationService(model, 1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> service.answer("hello"));
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                assertEquals(429, assertThrows(ApiProblem.class, () -> service.answer("second")).status());
            } finally {
                release.countDown();
            }
            assertEquals("Demo answer", first.get(5, TimeUnit.SECONDS));
            assertEquals("Demo answer", service.answer("third"));
        }
    }
}
