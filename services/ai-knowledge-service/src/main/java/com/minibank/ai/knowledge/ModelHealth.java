package com.minibank.ai.knowledge;

import dev.langchain4j.model.embedding.EmbeddingModel;
import org.springframework.boot.health.contributor.*;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Component("model")
@EnableScheduling
public class ModelHealth implements HealthIndicator {
    private final EmbeddingModel model;
    private volatile boolean ready;

    public ModelHealth(EmbeddingModel model) {
        this.model = model;
    }

    @Scheduled(initialDelay = 1000, fixedDelay = 60000)
    public void verify() {
        try {
            ready = model.embed("MiniBank public documentation readiness").content().vector().length > 0;
        } catch (Exception e) {
            ready = false;
        }
    }

    public Health health() {
        return ready ? Health.up().build() : Health.down().build();
    }
}
