package com.minibank.ai.orchestrator.graph;

import java.util.Set;

import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import tools.jackson.databind.*;

/** Asks the model what a message means. Callers validate the answer; it never carries identity or authority. */
@FunctionalInterface
public interface Interpreter {
    ObjectReader JSON = new ObjectMapper().reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    String ask(String instructions, String message);

    static Interpreter of(ChatModel model) {
        return (instructions, message) -> model.chat(ChatRequest.builder().temperature(0.0)
                .messages(SystemMessage.from(instructions), UserMessage.from(message)).build()).aiMessage().text();
    }

    /** Returns an object with exactly these keys, or fails. */
    default JsonNode read(String instructions, String message, String... keys) {
        return parse(ask(instructions, message), keys);
    }

    static JsonNode parse(String output, String... keys) {
        if (output == null || output.length() > 2000) throw new IllegalStateException("Invalid model output");
        JsonNode json;
        try {
            json = JSON.readTree(output);
        } catch (RuntimeException malformed) {
            throw new IllegalStateException("Invalid model output", malformed);
        }
        if (!json.isObject() || !Set.copyOf(json.propertyNames()).equals(Set.of(keys))) throw new IllegalStateException("Invalid model output");
        return json;
    }

    static String text(JsonNode value) {
        if (value.isNull()) return "";
        if (!value.isString() && !value.isNumber()) throw new IllegalStateException("Invalid model output");
        return value.asText().strip();
    }

    static Integer number(JsonNode value) {
        if (value.isNull()) return null;
        if (!value.isInt()) throw new IllegalStateException("Invalid model output");
        return value.intValue();
    }

    static <E extends Enum<E>> E option(Class<E> type, JsonNode value) {
        try {
            return Enum.valueOf(type, text(value));
        } catch (IllegalArgumentException unknown) {
            throw new IllegalStateException("Invalid model output", unknown);
        }
    }
}
