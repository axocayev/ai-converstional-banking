package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.minibank.ai.orchestrator.graph.KnowledgeRetrievalService.Snippet;

class KnowledgeVerificationTest {
    Snippet snippet(String text){return new Snippet(UUID.randomUUID(),2,"Synthetic policy",2,"",text,.8);}
    static final String SPRINT="2.1.9. “sprint” – minimum 1 həftədən maksimum 4 həftəyədək müddət;";
    static final Interpreter FIRST=(i,m)->KnowledgeSectionsTest.choose(true,"[1]",null),UNUSED=GraphRoutingTest.UNUSED;
    static KnowledgeVerificationLoop.Result run(Interpreter interpreter,KnowledgeVerificationLoop.Retriever retriever){return KnowledgeVerificationLoop.run(interpreter,"sprint nədir?",true,retriever);}
    @Test void sourceGroundedCompleteAnswerPassesWithoutRetry(){
        var calls=new AtomicInteger();var result=run(FIRST,(q,limit)->{calls.incrementAndGet();return new Snippet[]{snippet(SPRINT+"\n2.1.10. “sprint” planlaması – görüş;")};});
        assertEquals(1,calls.get());assertEquals("VERIFIED",result.verification().status());assertEquals(64,result.verification().evidenceChecksum().length());assertEquals("2.1.9",result.verification().clause());assertTrue(result.answer().startsWith("2.1.9."));assertFalse(result.answer().contains("2.1.10"));
    }
    @Test void incompleteEvidenceTriggersOneWiderRetrievalOfNewEvidence(){
        var calls=new AtomicInteger();var cut=snippet("2.1.9. “sprint” – minimum 1 həftədən maksimum");
        var result=run((i,m)->{assertFalse(m.contains("maksimum\n"));return FIRST.ask(i,m);},(q,limit)->calls.incrementAndGet()==1?new Snippet[]{cut}:new Snippet[]{cut,snippet(SPRINT)});
        assertEquals(2,calls.get());assertEquals(2,result.verification().attempts());assertTrue(result.answer().contains("maksimum 4"));
        var none=run((i,m)->KnowledgeSectionsTest.choose(true,"[]",null),(q,limit)->new Snippet[]{cut});assertEquals("NO_MATCH",none.verification().code());assertEquals(2,none.verification().attempts());
    }
    @Test void followUpsAreCompletedFromEarlierMessagesOnly(){
        assertEquals("bəs 3 illik?",KnowledgeAnswer.standalone(UNUSED,"","bəs 3 illik?"));
        assertEquals("Visa 3 illik neçədir?",KnowledgeAnswer.standalone((i,m)->{assertTrue(m.contains("- Visa 2 illik neçədir?"));return "{\"subject\":\"Visa\",\"detail\":\"qiymət\",\"question\":\"Visa 3 illik neçədir?\"}";},"- Visa 2 illik neçədir?","bəs 3 illik?"));
    }
    @Test void noEvidenceAmbiguityDeniedAndUnavailableNeverLoop(){
        assertEquals(1,run(UNUSED,(q,l)->new Snippet[0]).verification().attempts());
        var ambiguous=run((i,m)->KnowledgeSectionsTest.choose(true,"[1,2]",null),(q,l)->new Snippet[]{snippet("2.1.1. “epic” – ilk tərif;"),snippet("2.1.1. “epic” – başqa tərif;")});assertEquals("AMBIGUOUS",ambiguous.verification().code());assertEquals(1,ambiguous.verification().attempts());
        for(boolean deny:List.of(true,false)){var calls=new AtomicInteger();var result=run(UNUSED,(q,l)->{calls.incrementAndGet();if(deny)throw new SecurityException();throw new IllegalStateException();});assertEquals(1,calls.get());assertEquals(deny?"DENIED":"UNAVAILABLE",result.verification().status());}
    }
    @Test void unusableModelOutputNeverBecomesAnAnswer(){
        for(String output:List.of("text",KnowledgeSectionsTest.choose(true,"[9]",null),KnowledgeSectionsTest.choose(true,"[0]",null),KnowledgeSectionsTest.choose(true,"\"1\"",null))){
            var result=run((i,m)->output,(q,l)->new Snippet[]{snippet(SPRINT)});assertEquals("MODEL_UNAVAILABLE",result.verification().code(),output);assertFalse(result.answer().contains("sprint"));
        }
    }
    @Test void inventedWordingOrNumbersAndWrongClauseBindingFailIndependentVerification(){
        var source=snippet(SPRINT);
        for(var forged:List.of(new KnowledgeAnswer.Selection(KnowledgeAnswer.Outcome.SELECTED,"2.1.9. “sprint” – maksimum 8 həftə;",source,"2.1.9"),new KnowledgeAnswer.Selection(KnowledgeAnswer.Outcome.SELECTED,source.text(),source,"9.9")))assertEquals(KnowledgeVerifier.Code.SOURCE_MISMATCH,KnowledgeVerifier.verify(forged));
    }
    @Test void invalidCitationMetadataFailsClosedWithoutWideningRetrieval(){
        var calls=new AtomicInteger();var result=run(FIRST,(q,l)->{calls.incrementAndGet();return new Snippet[]{new Snippet(UUID.randomUUID(),0,"",2,"","2.1.1. “epic” – tərif;",.8)};});assertEquals(1,calls.get());assertEquals("INVALID_SOURCE",result.verification().code());assertEquals("UNAVAILABLE",result.verification().status());
    }
    @Test void aFailedCompositeTurnCannotClaimItsDisplayedAnswerWasVerified(){
        var identity=new BankingAgentState.Identity(UUID.randomUUID(),"alice",UUID.randomUUID());
        var data=new HashMap<String,Object>(BankingAgentState.initial(identity,"policy and accounts","","composite-test"));
        data.put("knowledgeVerification",new com.minibank.ai.AnswerVerification("VERIFIED","VERIFIED",1,UUID.randomUUID(),1,2,"2.1.9","a".repeat(64)));
        data.put("error","TOOL_AUTHORIZATION_DENIED");
        var result=GraphConversationService.finalizeVerification(new BankingAgentState(data,identity));
        var report=result.<com.minibank.ai.AnswerVerification>value("knowledgeVerification").orElseThrow();assertEquals("DENIED",report.status());assertEquals("GRAPH_FAILED",report.code());assertNull(report.documentId());
    }
}
