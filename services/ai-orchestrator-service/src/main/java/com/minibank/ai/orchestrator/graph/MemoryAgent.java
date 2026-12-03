package com.minibank.ai.orchestrator.graph;
import org.springframework.stereotype.Component;
/** Answers come from the request-bound memory function; this text applies when no customer memory is bound. */
@Component
public class MemoryAgent implements SpecialistAgent {
 public Intent intent(){return Intent.MEMORY;}
 public String respond(BankingAgentState state){return "Memory is available to signed-in customers only.";}
}
