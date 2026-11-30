package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.minibank.ai.orchestrator.graph.KnowledgeRetrievalService.Snippet;

class KnowledgeVerificationTest {
    Snippet snippet(String text){return new Snippet(UUID.randomUUID(),2,"Synthetic policy",2,"",text,.8);}
    @Test void sourceGroundedCompleteAnswerPassesWithoutRetry(){
        var calls=new AtomicInteger();var result=KnowledgeVerificationLoop.run("epic nədir?",(q,limit)->{calls.incrementAndGet();return new Snippet[]{snippet("2.1.11. “epic” – bir sprintdən çox vaxt tələb edən istəklər toplusu;")};});
        assertEquals(1,calls.get());assertEquals("VERIFIED",result.verification().status());assertEquals(1,result.verification().attempts());assertEquals(64,result.verification().evidenceChecksum().length());assertTrue(result.answer().startsWith("2.1.11."));
    }
    @Test void incompleteEvidenceTriggersOneRefinedWiderRetrieval(){
        var calls=new AtomicInteger();var result=KnowledgeVerificationLoop.run("sprint neçə həftədən ibarət ola bilər?",(q,limit)->{
            if(calls.incrementAndGet()==1){assertEquals(10,limit);return new Snippet[]{snippet("2.1.9. “sprint” – minimum 1 həftədən maksimum")};}
            assertEquals(20,limit);assertEquals("sprint həftədən",q);return new Snippet[]{snippet("2.1.9. “sprint” – minimum 1 həftədən maksimum 4 həftəyədək müddət;")};
        });
        assertEquals(2,calls.get());assertEquals("VERIFIED",result.verification().status());assertEquals(2,result.verification().attempts());assertTrue(result.answer().contains("maksimum 4"));
    }
    @Test void missingDurationCannotPassAsAnAnswerToHowManyWeeks(){
        var calls=new AtomicInteger();var result=KnowledgeVerificationLoop.run("sprint neçə həftədən ibarət ola bilər?",(q,limit)->{calls.incrementAndGet();return new Snippet[]{snippet("2.1.10. “sprint” – komandanın planlaşdırma görüşü;")};});
        assertEquals(2,calls.get());assertEquals("MISSING_DURATION",result.verification().code());assertEquals("NEEDS_CLARIFICATION",result.verification().status());assertFalse(result.answer().contains("planlaşdırma görüşü"));
    }
    @Test void noEvidenceAmbiguityDeniedAndUnavailableNeverLoop(){
        var none=KnowledgeVerificationLoop.run("epic nədir?",(q,l)->new Snippet[0]);assertEquals(1,none.verification().attempts());
        var ambiguous=KnowledgeVerificationLoop.run("epic nədir?",(q,l)->new Snippet[]{snippet("2.1.1. “epic” – ilk tərif;"),snippet("2.1.1. “epic” – başqa tərif;")});assertEquals("AMBIGUOUS",ambiguous.verification().code());assertEquals(1,ambiguous.verification().attempts());
        for(boolean deny:List.of(true,false)){var calls=new AtomicInteger();var result=KnowledgeVerificationLoop.run("policy",(q,l)->{calls.incrementAndGet();if(deny)throw new SecurityException();throw new IllegalStateException();});assertEquals(1,calls.get());assertEquals(deny?"DENIED":"UNAVAILABLE",result.verification().status());}
    }
    @Test void inventedWordingOrNumbersAndWrongClauseBindingFailIndependentVerification(){
        var source=snippet("2.1.9. “sprint” – minimum 1 həftədən maksimum 4 həftəyədək müddət;");
        var forged=new KnowledgeAnswer.Selection(KnowledgeAnswer.Outcome.SELECTED,"2.1.9. “sprint” – maksimum 8 həftə;",source,"2.1.9");assertEquals(KnowledgeVerifier.Code.SOURCE_MISMATCH,KnowledgeVerifier.verify("sprint nədir?",forged));
        var wrong=new KnowledgeAnswer.Selection(KnowledgeAnswer.Outcome.SELECTED,source.text(),source,"9.9");assertEquals(KnowledgeVerifier.Code.SOURCE_MISMATCH,KnowledgeVerifier.verify("sprint nədir?",wrong));
    }
    @Test void invalidCitationMetadataFailsClosedWithoutWideningRetrieval(){
        var calls=new AtomicInteger();var result=KnowledgeVerificationLoop.run("epic nədir?",(q,l)->{calls.incrementAndGet();return new Snippet[]{new Snippet(UUID.randomUUID(),0,"",2,"","2.1.1. “epic” – tərif;",.8)};});assertEquals(1,calls.get());assertEquals("INVALID_SOURCE",result.verification().code());assertEquals("UNAVAILABLE",result.verification().status());
    }
    @Test void aMatchingMarkdownHeadingDoesNotHideTheCompleteAnswerParagraph(){
        var result=KnowledgeVerificationLoop.run("Explain policy",(q,l)->new Snippet[]{snippet("# Policy\n\nPolicy requires explicit approval.")});
        assertEquals("VERIFIED",result.verification().status());assertEquals(1,result.verification().attempts());assertTrue(result.answer().contains("Policy requires explicit approval."));assertFalse(result.answer().contains("# Policy"));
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
