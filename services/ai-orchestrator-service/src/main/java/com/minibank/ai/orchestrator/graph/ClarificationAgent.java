package com.minibank.ai.orchestrator.graph;
import org.springframework.stereotype.Component;
/** Explicit read-only mock agent for AI-02; does not access any banking endpoint. */
@Component
public class ClarificationAgent implements SpecialistAgent {
 public Intent intent(){return Intent.CLARIFICATION;}
 public String respond(BankingAgentState state){return "Please clarify whether you need account, transfer, loan, deposit or banking documentation help. For broad questions, choose up to three topics.";}
}
