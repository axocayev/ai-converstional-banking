package com.minibank.ai.orchestrator;
import java.time.Duration;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
@Configuration
public class ModelConfiguration {
 @Bean public com.minibank.ai.orchestrator.graph.Interpreter interpreter(ChatModel model){return com.minibank.ai.orchestrator.graph.Interpreter.of(model);}
 @Bean public ChatModel chatModel(@Value("${OLLAMA_BASE_URL:http://ollama:11434}") String url,
 @Value("${AI_TEMPERATURE:0.2}") double temperature,@Value("${AI_CONTEXT_WINDOW:8192}") int context,
 @Value("${AI_MAX_OUTPUT_TOKENS:1024}") int output,@Value("${AI_TIMEOUT_SECONDS:120}") int timeout,
 @Value("${AI_THINK:false}") boolean think,@Value("${AI_CHAT_MODEL:qwen3:8b}") String modelId){
  if(temperature<0||temperature>2||context<512||output<1||output>=context||timeout<1)throw new IllegalArgumentException("Invalid model limits");
  return OllamaChatModel.builder().baseUrl(url).modelName(modelId).temperature(temperature).numCtx(context).numPredict(output)
   .think(think).returnThinking(false).timeout(Duration.ofSeconds(timeout)).maxRetries(0).logRequests(false).logResponses(false).build();
 }
}
