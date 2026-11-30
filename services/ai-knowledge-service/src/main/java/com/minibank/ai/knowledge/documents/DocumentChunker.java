package com.minibank.ai.knowledge.documents;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.stereotype.Component;
import static com.minibank.ai.knowledge.documents.Documents.*;

@Component
public class DocumentChunker {
    public static final int SIZE=1200, OVERLAP=180, MAX_CHUNKS=600;
    public List<Chunk> split(List<Page> pages){
        var chunks=new ArrayList<Chunk>();String section="";
        for(var page:pages){
            // Partition at headings so citations do not attribute text to the following section.
            var parts=new ArrayList<Map.Entry<String,String>>();StringBuilder body=new StringBuilder();
            for(String line:page.text().replace("\r\n","\n").split("\n")){
                if(line.matches("#{1,6}\\s+.+")){
                    if(!body.isEmpty()){parts.add(Map.entry(section,body.toString()));body.setLength(0);}
                    section=line.replaceFirst("^#{1,6}\\s+","");if(section.length()>200)section=section.substring(0,200);
                }
                body.append(line).append('\n');
            }
            if(!body.isEmpty())parts.add(Map.entry(section,body.toString()));
            for(var part:parts){String text=part.getValue().strip();
                for(int start=0;start<text.length();){
                    int end=Math.min(start+SIZE,text.length());if(end<text.length()&&Character.isHighSurrogate(text.charAt(end-1)))end--;
                    String value=text.substring(start,end).strip();
                    if(!value.isBlank())chunks.add(new Chunk(chunks.size(),page.number(),part.getKey(),value,SafeDocumentParser.checksum(value.getBytes(StandardCharsets.UTF_8))));
                    if(chunks.size()>MAX_CHUNKS)throw SafeDocumentParser.bad("CHUNK_LIMIT","Document has too many chunks");
                    if(end==text.length())break;
                    start=end-OVERLAP;if(Character.isLowSurrogate(text.charAt(start)))start++;
                }
            }
        }
        if(chunks.isEmpty())throw SafeDocumentParser.bad("DOCUMENT_TEXT","Document contains no text");
        return List.copyOf(chunks);
    }
}
