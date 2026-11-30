package com.minibank.ai.orchestrator.graph;
import org.springframework.stereotype.Component;
/** Explicit read-only mock agent for AI-02; does not access any banking endpoint. */
@Component
public class LoanAgent implements SpecialistAgent {
 public Intent intent(){return Intent.LOAN;}
 public String respond(BankingAgentState state){return "Loan agent selected. No application, approval or disbursement has been performed.";}
}
