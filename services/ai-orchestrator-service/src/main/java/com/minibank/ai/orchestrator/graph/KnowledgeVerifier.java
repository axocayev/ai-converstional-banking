package com.minibank.ai.orchestrator.graph;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Independent deterministic checks over the exact authorized evidence supplied by retrieval. */
final class KnowledgeVerifier {
    enum Code { VERIFIED, NO_EVIDENCE, NO_MATCH, AMBIGUOUS, INVALID_SOURCE, SOURCE_MISMATCH, INCOMPLETE }
    private KnowledgeVerifier() {}
    static Code verify(KnowledgeAnswer.Selection answer){
        if(answer.outcome()!=KnowledgeAnswer.Outcome.SELECTED)return Code.valueOf(answer.outcome().name());
        var source=answer.source();
        if(source==null||source.documentId()==null||source.version()<1||source.title()==null||source.title().isBlank()||source.text()==null||source.text().length()>1200||source.page()!=null&&source.page()<1||!Double.isFinite(source.similarity())||Math.abs(source.similarity())>1.000001||answer.clause()==null||answer.clause().length()>64)return Code.INVALID_SOURCE;
        if(answer.passage()==null)return Code.SOURCE_MISMATCH;
        String text=KnowledgeAnswer.clean(answer.passage());
        if(text.isBlank()||!KnowledgeAnswer.clean(source.text()).contains(text))return Code.SOURCE_MISMATCH;
        if(!text.contains(KnowledgeAnswer.clean(answer.brief())))return Code.SOURCE_MISMATCH;
        if(!answer.clause().isEmpty()&&!text.startsWith(answer.clause()+"."))return Code.SOURCE_MISMATCH;
        if(!text.matches("(?s).*[;.!?]$")&&!KnowledgeSections.endsWithRow(source.text(),answer.passage()))return Code.INCOMPLETE;
        return Code.VERIFIED;
    }
    static boolean retryable(Code code){return code==Code.NO_MATCH||code==Code.INCOMPLETE;}
    static String checksum(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception impossible){throw new IllegalStateException(impossible);}}
}
