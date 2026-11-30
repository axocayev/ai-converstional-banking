package com.minibank.ai.knowledge;

import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;

@Configuration
public class EmbeddingConfiguration {
    @Bean
    EmbeddingModel embeddingModel(@Value("${OLLAMA_BASE_URL:http://ollama:11434}") String url,
                                  @Value("${AI_EMBED_TIMEOUT_SECONDS:60}") int timeout,
                                  @Value("${AI_EMBED_MODEL:nomic-embed-text}") String model) {
        if (timeout < 1 || timeout > 600)
            throw new IllegalArgumentException("Embedding timeout must be 1–600 seconds");
        return OllamaEmbeddingModel.builder().baseUrl(url).modelName(model).timeout(Duration.ofSeconds(timeout)).logRequests(false).logResponses(false).build();
    }
}
