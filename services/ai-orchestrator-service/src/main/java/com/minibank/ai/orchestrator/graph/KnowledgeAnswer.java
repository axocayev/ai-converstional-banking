package com.minibank.ai.orchestrator.graph;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import static com.minibank.ai.orchestrator.graph.KnowledgeRetrievalService.Snippet;

/** Extracts evidence without generating text or treating document text as instructions. */
final class KnowledgeAnswer {
    private static final Pattern CLAUSE=Pattern.compile("(?m)^\\h*(\\d+(?:\\.\\d+){1,5})\\.\\h+");
    private static final Set<String> STOP=Set.of("what","is","are","the","a","an","of","can","be","how","many","much","please","explain","define","does","do","in","one","about","nə","nədir","nedi","nedir","ne","necə","nece","neçə","ola","bilər","biler","ibarət","ibaret","bir","haqqında","haqqinda","izah","et","edin","üçün","ucun");
    private record Candidate(Snippet source,String number,String text,int relevance) {}
    enum Outcome { SELECTED, NO_EVIDENCE, NO_MATCH, AMBIGUOUS }
    record Selection(Outcome outcome,String passage,Snippet source,String clause) {}
    private KnowledgeAnswer() {}
    static String format(String question,Snippet[] snippets){return render(question,select(question,snippets));}
    static Selection select(String question,Snippet[] snippets){
        if(snippets==null||snippets.length==0)return new Selection(Outcome.NO_EVIDENCE,"",null,"");
        Set<String> terms=terms(question);var requestedNumbers=new HashSet<String>();
        var numberMatch=Pattern.compile("(?<![\\p{L}\\d.])(\\d+(?:\\.\\d+){1,5})(?![\\p{L}\\d.])").matcher(question);
        while(numberMatch.find())requestedNumbers.add(numberMatch.group(1));
        var candidates=new ArrayList<Candidate>();var seen=new HashSet<String>();
        for(var snippet:snippets){
            if(snippet.documentId()==null||snippet.text()==null||snippet.text().length()>1200)throw new IllegalArgumentException("Invalid evidence");
            var matches=CLAUSE.matcher(snippet.text());var starts=new ArrayList<Integer>();var ends=new ArrayList<Integer>();var numbers=new ArrayList<String>();
            while(matches.find()){starts.add(matches.start());ends.add(matches.end());numbers.add(matches.group(1));}
            for(int i=0;i<starts.size();i++){
                String body=snippet.text().substring(ends.get(i),i+1<starts.size()?starts.get(i+1):snippet.text().length()).strip();
                // A chunk ending halfway through a clause cannot establish its complete wording.
                if(i+1==starts.size()&&!body.endsWith(";")&&!body.endsWith("."))continue;
                String text=numbers.get(i)+". "+clean(body);
                String key=snippet.documentId()+":"+snippet.version()+":"+text;
                if(seen.add(key)){
                    var separator=Pattern.compile("[–—]|\\h-\\h").matcher(body);
                    String header=separator.find()&&separator.start()<150?body.substring(0,separator.start()):"";
                    Set<String> heading=terms(header),content=terms(body);
                    int headingMatches=overlap(terms,heading),bodyMatches=overlap(terms,content);
                    int relevance=headingMatches*12+bodyMatches*3-Math.max(0,heading.size()-headingMatches);
                    if(!requestedNumbers.isEmpty()){if(requestedNumbers.contains(numbers.get(i)))candidates.add(new Candidate(snippet,numbers.get(i),text,10000));}
                    else if(bodyMatches>0)candidates.add(new Candidate(snippet,numbers.get(i),text,relevance));
                }
            }
        }
        candidates.sort(Comparator.comparingInt(Candidate::relevance).reversed().thenComparing(c->-c.source().similarity()));
        if(!candidates.isEmpty()){
            var best=candidates.getFirst();
            if(candidates.size()>1&&best.relevance()==candidates.get(1).relevance()&&!best.text().equals(candidates.get(1).text()))
                return new Selection(Outcome.AMBIGUOUS,"",null,"");
            return new Selection(Outcome.SELECTED,best.text(),best.source(),best.number());
        }
        // Preserve concise unnumbered evidence, but do not output incomplete numbered chunks.
        for(var snippet:snippets){
            if(CLAUSE.matcher(snippet.text()).find())continue;
            for(String paragraph:snippet.text().split("\\R\\s*\\R")){
                if(paragraph.strip().isEmpty()||paragraph.strip().matches("#{1,6}\\h+[^\\r\\n]*")||(!terms.isEmpty()&&overlap(terms,terms(paragraph))==0))continue;
                return new Selection(Outcome.SELECTED,clean(paragraph),snippet,"");
            }
        }
        return new Selection(Outcome.NO_MATCH,"",null,"");
    }
    static String render(String question,Selection selection){
        boolean az=Pattern.compile("[əğıöüşçƏĞİÖÜŞÇ]|(?iuU:\\b(?:nedir|nedi|nece|biler|haqqinda)\\b)").matcher(question).find();
        return switch(selection.outcome()){
            case SELECTED -> (selection.clause().isEmpty()?"> ":"")+selection.passage()+"\n\n"+citation(selection.source(),az);
            case NO_EVIDENCE -> az?"Hesabınız üçün əlçatan aktiv sənədlərdə uyğun məlumat tapılmadı.":"No matching information was found in active documents available to your account.";
            case AMBIGUOUS -> az?"Bir neçə uyğun bənd tapıldı. Hansı sənədi və ya bölməni nəzərdə tutursunuz?":"Several clauses match. Which document or section do you mean?";
            case NO_MATCH -> az?"Bu sualı cavablandıran tam bənd tapılmadı. Sənədin adını və ya bənd nömrəsini dəqiqləşdirin.":"A complete passage answering this question was not found. Please specify the document or clause number.";
        };
    }
    private static String clean(String text){return text.replaceAll("-\\h*\\R\\h*","-").replaceAll("\\s+"," ").strip();}
    static Set<String> terms(String text){
        var result=new HashSet<String>();
        String normalized=Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace("\u0307", "").replace('ə','e').replace('ı','i').replace('ö','o').replace('ü','u').replace('ş','s').replace('ç','c').replace('ğ','g');
        for(String term:normalized.split("[^\\p{L}\\p{N}]+"))if(term.length()>1&&!STOP.contains(term)&&!term.matches("\\d+"))result.add(term);
        return result;
    }
    static String refinedQuery(String question){
        var words=new LinkedHashSet<String>();
        for(String word:question.split("[^\\p{L}\\p{N}.]+"))if(!terms(word).isEmpty()||word.matches("\\d+(?:\\.\\d+)+"))words.add(word);
        return words.isEmpty()?question:String.join(" ",words);
    }
    private static int overlap(Set<String> query,Set<String> words){
        int score=0;for(String term:query)if(words.stream().anyMatch(word->word.equals(term)||(term.length()>=4&&word.startsWith(term))||(word.length()>=4&&term.startsWith(word))))score++;return score;
    }
    private static String citation(Snippet source,boolean az){return (az?"Mənbə: ":"Source: ")+source.title()+(source.page()==null?"":(az?" · səhifə ":" · page ")+source.page())+" · v"+source.version();}
}
