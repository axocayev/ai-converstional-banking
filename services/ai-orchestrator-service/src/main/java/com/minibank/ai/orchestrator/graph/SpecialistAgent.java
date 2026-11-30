package com.minibank.ai.orchestrator.graph;
public interface SpecialistAgent {
 Intent intent();
 /** AI-02 agents cannot return arbitrary state patches or authenticated identity. */
 String respond(BankingAgentState state);
}
