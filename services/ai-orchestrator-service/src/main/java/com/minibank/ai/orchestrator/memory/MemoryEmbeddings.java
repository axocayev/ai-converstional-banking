package com.minibank.ai.orchestrator.memory;

import java.time.Duration;
import java.util.*;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Optional capability: an unavailable model yields an empty result and memory falls back to word matching. */
@Component
public class MemoryEmbeddings {
    private final EmbeddingModel model;
    private final String modelId;

    @org.springframework.beans.factory.annotation.Autowired
    public MemoryEmbeddings(@Value("${OLLAMA_BASE_URL:http://ollama:11434}") String url, @Value("${AI_EMBED_MODEL:nomic-embed-text}") String modelId) {
        this(OllamaEmbeddingModel.builder().baseUrl(url).modelName(modelId).timeout(Duration.ofSeconds(10)).maxRetries(0).logRequests(false).logResponses(false).build(), modelId);
    }

    MemoryEmbeddings(EmbeddingModel model, String modelId) {
        this.model = model;
        this.modelId = modelId;
    }

    public String modelId() {
        return modelId;
    }

    public Optional<float[]> fact(String text) {
        return embed("search_document: " + text);
    }

    public Optional<float[]> question(String text) {
        return embed("search_query: " + text);
    }

    private Optional<float[]> embed(String text) {
        try {
            return Optional.of(model.embed(text).content().vector());
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    static String encode(float[] vector) {
        var text = new StringJoiner(",");
        for (float value : vector) text.add(Float.toString(value));
        return text.toString();
    }

    static float[] decode(String text) {
        String[] parts = text.split(",");
        float[] vector = new float[parts.length];
        for (int i = 0; i < parts.length; i++) vector[i] = Float.parseFloat(parts[i]);
        return vector;
    }

    static double similarity(float[] a, float[] b) {
        if (a.length != b.length) return 0;
        double dot = 0, left = 0, right = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            left += a[i] * a[i];
            right += b[i] * b[i];
        }
        return left == 0 || right == 0 ? 0 : dot / Math.sqrt(left * right);
    }
}
