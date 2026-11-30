package com.minibank.ai.orchestrator.graph;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** Independent deterministic checks over the exact authorized evidence supplied by retrieval. */
final class KnowledgeVerifier {
    enum Code { VERIFIED, NO_EVIDENCE, NO_MATCH, AMBIGUOUS, INVALID_SOURCE, SOURCE_MISMATCH, INCOMPLETE, MISSING_DURATION }
    private KnowledgeVerifier() {}
    static Code verify(String question,KnowledgeAnswer.Selection answer){
        if(answer.outcome()!=KnowledgeAnswer.Outcome.SELECTED)return Code.valueOf(answer.outcome().name());
        var source=answer.source();
        if(source==null||source.documentId()==null||source.version()<1||source.title()==null||source.title().isBlank()||source.text()==null||source.text().length()>1200||source.page()!=null&&source.page()<1||!Double.isFinite(source.similarity())||Math.abs(source.similarity())>1.000001||answer.clause()==null||answer.clause().length()>64)return Code.INVALID_SOURCE;
        if(answer.passage()==null)return Code.SOURCE_MISMATCH;
        String text=normalize(answer.passage());
        if(text.isBlank()||!normalize(source.text()).contains(text))return Code.SOURCE_MISMATCH;
        if(!answer.clause().isEmpty()&&!text.startsWith(answer.clause()+"."))return Code.SOURCE_MISMATCH;
        if(!text.matches("(?s).*[;.!?]$"))return Code.INCOMPLETE;
        boolean duration=Pattern.compile("(?iuU)(neçə|nece|how many|how long).*(həft|heft|week|gün|gun|day|ay|month)|(?:həft|heft|week|gün|gun|day|ay|month).*(neçə|nece|how many|how long)").matcher(question).find();
        if(duration&&!Pattern.compile("(?iuU)\\d+[^;.!?]{0,100}(həft|heft|week|gün|gun|day|ay|month)").matcher(text).find())return Code.MISSING_DURATION;
        return Code.VERIFIED;
    }
    static boolean retryable(Code code){return code==Code.NO_MATCH||code==Code.INCOMPLETE||code==Code.MISSING_DURATION;}
    static String checksum(String text){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}catch(Exception impossible){throw new IllegalStateException(impossible);}}
    private static String normalize(String value){return value.replaceAll("-\\h*\\R\\h*","-").replaceAll("\\s+"," ").strip();}
}
