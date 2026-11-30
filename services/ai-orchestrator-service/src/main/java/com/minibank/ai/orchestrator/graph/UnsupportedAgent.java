package com.minibank.ai.orchestrator.graph;
import org.springframework.stereotype.Component;
/** Explicit read-only mock agent for AI-02; does not access any banking endpoint. */
@Component
public class UnsupportedAgent implements SpecialistAgent {
 public Intent intent(){return Intent.UNSUPPORTED;}
 public String respond(BankingAgentState state){return "This request is outside the supported MiniBank AI topics.";}
}
