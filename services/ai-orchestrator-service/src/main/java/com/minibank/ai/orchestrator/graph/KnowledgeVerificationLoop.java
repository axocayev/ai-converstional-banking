package com.minibank.ai.orchestrator.graph;

import com.minibank.ai.AnswerVerification;
import static com.minibank.ai.orchestrator.graph.KnowledgeRetrievalService.Snippet;

/** Two retrieval attempts maximum. Every attempt uses the same authenticated retrieval boundary. */
final class KnowledgeVerificationLoop {
    interface Retriever { Snippet[] fetch(String question,int limit); }
    record Result(String answer,AnswerVerification verification) {}
    static Result run(String question,Retriever retriever){
        for(int attempt=1;attempt<=2;attempt++){
            Snippet[] evidence;
            try{evidence=retriever.fetch(attempt==1?question:KnowledgeAnswer.refinedQuery(question),attempt==1?10:20);}
            catch(SecurityException denied){return failure("Document access is denied.","DENIED","ACCESS_DENIED",attempt);}
            catch(RuntimeException unavailable){return failure("Verified bank documents are temporarily unavailable. Please retry later.","UNAVAILABLE","RETRIEVAL_UNAVAILABLE",attempt);}
            KnowledgeAnswer.Selection selection;
            KnowledgeVerifier.Code code;
            try{
                if(evidence==null)throw new IllegalArgumentException("Missing evidence");
                selection=KnowledgeAnswer.select(question,evidence);code=KnowledgeVerifier.verify(question,selection);
            }catch(RuntimeException invalid){return failure("The document evidence could not be verified. Please retry later.","UNAVAILABLE","INVALID_SOURCE",attempt);}
            if(code==KnowledgeVerifier.Code.VERIFIED){
                var source=selection.source();
                return new Result(KnowledgeAnswer.render(question,selection),new AnswerVerification("VERIFIED",code.name(),attempt,source.documentId(),source.version(),source.page(),selection.clause(),KnowledgeVerifier.checksum(source.text())));
            }
            if(attempt<2&&KnowledgeVerifier.retryable(code))continue;
            if(code==KnowledgeVerifier.Code.INVALID_SOURCE||code==KnowledgeVerifier.Code.SOURCE_MISMATCH)return failure("The document evidence could not be verified. Please retry later.","UNAVAILABLE",code.name(),attempt);
            var safe=selection.outcome()==KnowledgeAnswer.Outcome.SELECTED?new KnowledgeAnswer.Selection(KnowledgeAnswer.Outcome.NO_MATCH,"",null,""):selection;
            return failure(KnowledgeAnswer.render(question,safe),"NEEDS_CLARIFICATION",code.name(),attempt);
        }
        throw new IllegalStateException("Retrieval attempt budget exceeded");
    }
    private static Result failure(String answer,String status,String code,int attempts){return new Result(answer,new AnswerVerification(status,code,attempts,null,null,null,null,null));}
    private KnowledgeVerificationLoop() {}
}
