package com.minibank.ai.orchestrator.graph;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.minibank.ai.orchestrator.graph.KnowledgeRetrievalService.Snippet;

/** Text as extracted from a PDF: wrapped lines, plain headings, no blank lines and chunks cut mid-word. */
class KnowledgeSectionsTest {
    private static final UUID DOCUMENT=UUID.randomUUID();
    private static final String FIRST="""
            DOC-01 • Kiçik və orta biznes • 28.11.2026
            Biznes kreditlərinin şərtləri
            Açıq mənbələrdən hazırlanmış məlumat xülasəsi. Mənbələrə baxış tarixi 28 noyabr
            2026.
            Ani kredit [1]
            Ən azı 6 aylıq hesab tarixçəsi olan müştərilər üçün nəzərdə tutulur.
            Maksimum kredit məbləği 500 000 AZN, maksimum müddət 24 ay, illik nominal faiz 13,5%-dən
            başlayır. Birdəfəlik komissiya 1%-dir.
            Sahibkar krediti və kredit xətti [2]
            Maksimum məbləğ 300 000 AZN, maksimum müddət 36 ay, illik nominal faiz 14,5%-dən
            başlayır. Xidmət haqqı 1%-dir.
            Müqayisə nümunəsi
            30 aylıq m""";
    /** Older chunks are cut at exactly 1200 characters. */
    private static final String CUT="Ümumi "+"x".repeat(1200-9-FIRST.length())+".\n"+FIRST;
    private static final String SECOND="""
            qdim edilir.
            Yekun təklif müraciətin qiymətləndirilməsindən sonra formalaşır.
            Mənbələr
            [1] Ani kredit""";
    static Snippet snippet(String text){return new Snippet(DOCUMENT,1,"ani-kredit",1,"",text,.8);}
    static String choose(boolean same,String passages,String answer){return "{\"asked\":\"loan\",\"found\":\"loan\",\"same\":"+same+",\"passages\":"+passages+",\"answer\":"+(answer==null?null:"\""+answer+"\"")+"}";}
    static KnowledgeVerificationLoop.Result ask(Interpreter interpreter,Snippet... evidence){return KnowledgeVerificationLoop.run(interpreter,"question",true,(q,limit)->evidence);}
    @Test void startsWithTheShortAnswerAndQuotesOnlyTheChosenSection(){
        var result=ask((i,m)->{
            int number=0;var matcher=java.util.regex.Pattern.compile("\\[(\\d+)] ani-kredit › Ani kredit").matcher(m);if(matcher.find())number=Integer.parseInt(matcher.group(1));
            return choose(true,"["+number+"]","Maksimum kredit məbləği 500 000 AZN");
        },snippet(SECOND),snippet(CUT));
        assertEquals("VERIFIED",result.verification().status());assertEquals("Maksimum kredit məbləği 500 000 AZN",result.answer().lines().findFirst().orElseThrow());
        assertTrue(result.answer().contains("\n\n> Ani kredit"));assertFalse(result.answer().contains("300 000"));assertTrue(result.answer().contains("səhifə 1"));
    }
    @Test void aShortAnswerThatIsNotInTheSourceIsNeverShown(){
        var source=snippet("Ani kredit\nMaksimum məbləğ 500 000 AZN. Müddət 24 ay.");
        var result=ask((i,m)->choose(true,"[1]","900 000 AZN"),source);assertEquals("VERIFIED",result.verification().status());assertFalse(result.answer().contains("900 000"));
        assertEquals(KnowledgeVerifier.Code.SOURCE_MISMATCH,KnowledgeVerifier.verify(new KnowledgeAnswer.Selection(KnowledgeAnswer.Outcome.SELECTED,source.text(),source,"","900 000 AZN")));
    }
    @Test void aShortAnswerThatOnlyRepeatsTheHeadingIsNotShown(){
        var result=ask((i,m)->choose(true,"[1]","Ani kredit"),snippet("Ani kredit\nAni kredit biznes üçündür. Maksimum məbləğ 500 000 AZN."));
        assertEquals("VERIFIED",result.verification().status());assertTrue(result.answer().startsWith("> "),result.answer());
    }
    @Test void anotherProductsTermsAreNeverGivenAsTheAnswer(){
        var result=ask((i,m)->choose(false,"[1]","Maksimum məbləğ 500 000 AZN"),snippet("Ani kredit\nMaksimum məbləğ 500 000 AZN. Müddət 24 ay."));
        assertEquals("NO_MATCH",result.verification().code());assertFalse(result.answer().contains("500 000"));
    }
    @Test void asksWhichProductWhenSeveralMatch(){
        var result=ask((i,m)->choose(true,"[1,2]",null),snippet("Ani kredit [1]\nMaksimum məbləğ 500 000 AZN.\nSahibkar krediti [2]\nMaksimum məbləğ 300 000 AZN."));
        assertEquals("AMBIGUOUS",result.verification().code());assertFalse(result.answer().contains("AZN"));assertTrue(result.answer().contains("• Ani kredit\n• Sahibkar krediti"),result.answer());
    }
    @Test void cutOffSentencesAreNeverQuoted(){
        for(String text:List.of(CUT,SECOND))for(var section:KnowledgeSections.split(text,"")){assertFalse(section.passage().contains("30 aylıq m"));assertFalse(section.passage().contains("qdim"));}
    }
    @Test void listsAndTablesWithoutFullStopsCanBeQuoted(){
        var result=ask((i,m)->choose(true,"[1]","Maksimum məbləğ: 500 000 AZN"),snippet("Ani kredit\n• Maksimum məbləğ: 500 000 AZN\n• Müddət: 24 ay\n• Komissiya: 1%\nSahibkar krediti\n• Maksimum məbləğ: 300 000 AZN\n• Müddət: 36 ay"));
        assertEquals("VERIFIED",result.verification().status());assertTrue(result.answer().startsWith("Maksimum məbləğ: 500 000 AZN\n"),result.answer());assertFalse(result.answer().contains("300 000"));
    }
    @Test void storedHeadingPathIsShownToTheModel(){
        ask((i,m)->{assertTrue(m.contains("Products › Sahibkar krediti › Şərtlər"),m);return choose(true,"[1]",null);},new Snippet(DOCUMENT,1,"Products",null,"Sahibkar krediti › Şərtlər","## Şərtlər\nMaksimum məbləğ 300 000 AZN. Müddət 36 ay.",.8));
    }
}
