package com.minibank.ai.knowledge.documents;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import com.minibank.ai.DocumentText;
import static com.minibank.ai.knowledge.documents.Documents.*;

/** Chunks follow headings and end at complete clauses, sentences or rows; only unbroken text is cut with an overlap. */
@Component
public class DocumentChunker {
    public static final int SIZE=DocumentText.CHUNK_SIZE, OVERLAP=180, MAX_CHUNKS=600;
    private static final Pattern CLAUSE=Pattern.compile("(?m)^\\h*\\d+(?:\\.\\d+){1,5}\\.\\h+"), SENTENCE=Pattern.compile("[.;!?](?=\\s)");
    private record Part(String section,String text) {}

    public List<Chunk> split(List<Page> pages){
        var chunks=new ArrayList<Chunk>();var headings=new TreeMap<Integer,String>();
        for(var page:pages)for(var part:parts(page.text(),headings)){
            String text=part.text().strip();
            for(int start=0;start<text.length();){
                int end=Math.min(start+SIZE,text.length()),next=end;
                if(end<text.length()){
                    int clean=boundary(text.substring(start,end));
                    if(clean>0)next=end=start+clean;
                    else{if(Character.isHighSurrogate(text.charAt(end-1)))end--;next=end-OVERLAP;if(Character.isLowSurrogate(text.charAt(next)))next++;}
                }
                String value=text.substring(start,end).strip();
                if(!value.isBlank())chunks.add(new Chunk(chunks.size(),page.number(),part.section(),value,SafeDocumentParser.checksum(value.getBytes(StandardCharsets.UTF_8))));
                if(chunks.size()>MAX_CHUNKS)throw SafeDocumentParser.bad("CHUNK_LIMIT","Document has too many chunks");
                start=next;
            }
        }
        if(chunks.isEmpty())throw SafeDocumentParser.bad("DOCUMENT_TEXT","Document contains no text");
        return List.copyOf(chunks);
    }

    /** Plain headings have no level, so they sit below the current Markdown headings and replace each other. */
    private static List<Part> parts(String text,TreeMap<Integer,String> headings){
        var parts=new ArrayList<Part>();var body=new StringBuilder();boolean content=false;
        for(var line:DocumentText.read(text)){
            boolean markdown=line.kind()==DocumentText.Kind.MARKDOWN_HEADING,plain=line.kind()==DocumentText.Kind.HEADING;
            if(markdown||plain){
                if(content){parts.add(new Part(section(headings),body.toString()));body.setLength(0);}
                if(markdown){headings.tailMap(line.level(),true).clear();headings.put(line.level(),line.text());}
                else if(content||!headings.containsKey(7))headings.put(7,line.text());
                else headings.merge(7,line.text(),(parent,child)->parent+" › "+child);
                content=false;
            }else if(line.kind()!=DocumentText.Kind.BLANK)content=true;
            body.append(markdown?"#".repeat(line.level())+" ":"").append(line.text()).append('\n');
        }
        if(!body.toString().isBlank())parts.add(new Part(section(headings),body.toString()));
        return parts;
    }
    private static String section(TreeMap<Integer,String> headings){String path=String.join(" › ",headings.values());return path.length()>200?path.substring(path.length()-200):path;}

    private static int boundary(String window){
        int clean=0;var clauses=CLAUSE.matcher(window);boolean numbered=false;
        while(clauses.find()){numbered=true;clean=clauses.start();}
        if(numbered)return clean;
        var sentences=SENTENCE.matcher(window);while(sentences.find())clean=sentences.end();
        int offset=0;
        for(var line:window.substring(0,Math.max(0,window.lastIndexOf('\n'))).split("\n",-1)){
            offset+=line.length()+1;
            if(offset>clean&&DocumentText.read(line).stream().anyMatch(l->l.kind()==DocumentText.Kind.ROW)&&offset<window.length()&&!Character.isLowerCase(window.charAt(offset)))clean=offset;
        }
        return clean<SIZE/4?0:clean;
    }

    /** Rebuilds page text from stored chunks, so reindexing applies current chunking without the original file. */
    static List<Page> rejoin(List<Chunk> chunks){
        var pages=new ArrayList<Page>();StringBuilder text=null;Integer page=null;String previous="";
        for(var chunk:chunks){
            if(text==null||!Objects.equals(page,chunk.page())){
                if(text!=null)pages.add(new Page(page,text.toString()));
                text=new StringBuilder(chunk.text());page=chunk.page();
            }else{
                int overlap=Math.min(OVERLAP,Math.min(previous.length(),chunk.text().length()));
                while(overlap>=OVERLAP/2&&!previous.endsWith(chunk.text().substring(0,overlap)))overlap--;
                if(overlap>=OVERLAP/2)text.append(chunk.text().substring(overlap));else text.append('\n').append(chunk.text());
            }
            previous=chunk.text();
        }
        if(text!=null)pages.add(new Page(page,text.toString()));
        return pages;
    }
}
