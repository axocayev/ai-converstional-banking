package com.minibank.ai.knowledge.documents;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.stream.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;
import com.minibank.foundation.ApiProblem;
import static com.minibank.ai.knowledge.documents.Documents.*;

@Component
public class SafeDocumentParser {
    public static final int MAX_BYTES=5*1024*1024, MAX_TEXT=500_000, MAX_PAGES=200;
    private final ContentScanner scanner;
    public SafeDocumentParser(ContentScanner scanner){this.scanner=scanner;}
    public List<Page> parse(String filename,String mime,byte[] bytes){
        if(bytes.length==0||bytes.length>MAX_BYTES)throw bad("FILE_SIZE","File must contain 1–5242880 bytes");
        if(filename==null||filename.length()>200||filename.contains("/")||filename.contains("\\")||filename.contains("\0"))throw bad("FILE_NAME","Invalid filename");
        String extension=filename.substring(filename.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        String expected=switch(extension){case "pdf"->"application/pdf";case "docx"->"application/vnd.openxmlformats-officedocument.wordprocessingml.document";case "txt"->"text/plain";case "md","markdown"->"text/markdown";default->throw bad("FILE_FORMAT","Supported formats: PDF, DOCX, TXT, Markdown");};
        String type=mime==null?"":mime.split(";",2)[0].strip().toLowerCase(Locale.ROOT);
        if(!expected.equals(type)&&!(extension.matches("md|markdown")&&type.equals("text/plain")))throw bad("FILE_MIME","MIME type must match the file extension");
        scanner.requireClean(bytes);
        try{
            List<Page> pages=switch(extension){
                case "pdf"->pdf(bytes);
                case "docx"->docx(bytes);
                default->List.of(new Page(null,utf8(bytes)));
            };
            int length=pages.stream().mapToInt(p->p.text().length()).sum();
            if(length==0||length>MAX_TEXT||pages.stream().allMatch(p->p.text().isBlank()))throw bad("DOCUMENT_TEXT","Document must contain bounded extractable text; OCR is not supported");
            return List.copyOf(pages);
        }catch(ApiProblem rejected){throw rejected;}
        catch(Exception failure){throw bad("UNSAFE_DOCUMENT","Document is malformed, encrypted or unsafe to parse");}
    }
    private List<Page> pdf(byte[] bytes)throws IOException{
        if(bytes.length<5||!new String(bytes,0,5,StandardCharsets.US_ASCII).equals("%PDF-"))throw bad("FILE_SIGNATURE","Invalid PDF signature");
        try(var document=Loader.loadPDF(bytes)){
            if(document.isEncrypted()||document.getNumberOfPages()>MAX_PAGES||!document.getCurrentAccessPermission().canExtractContent())throw bad("UNSAFE_PDF","Encrypted, restricted or oversized PDF");
            var stripper=new PDFTextStripper();var pages=new ArrayList<Page>();int total=0;
            for(int i=1;i<=document.getNumberOfPages();i++){stripper.setStartPage(i);stripper.setEndPage(i);String text=stripper.getText(document);total+=text.length();if(total>MAX_TEXT)throw bad("DOCUMENT_TEXT","Extracted text exceeds limit");pages.add(new Page(i,text));}
            return pages;
        }
    }
    private List<Page> docx(byte[] bytes)throws Exception{
        byte[] xml=null;int total=0,entries=0;boolean contentType=false;
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))){
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                if(++entries>1000||entry.getName().contains("..")||entry.getName().startsWith("/")||entry.getName().contains("\\"))throw bad("UNSAFE_ARCHIVE","Invalid DOCX archive");
                String name=entry.getName();
                if(name.endsWith(".rels")||name.toLowerCase(Locale.ROOT).contains("vbaproject")||name.startsWith("word/embeddings/")){
                    byte[] data=zip.readNBytes(MAX_BYTES+1);total+=data.length;
                    if(name.endsWith(".rels"))validateRelationships(data);
                    if(!name.endsWith(".rels"))throw bad("UNSAFE_DOCX","Embedded objects and macros are not allowed");
                }else{
                    byte[] data=zip.readNBytes(MAX_BYTES+1);total+=data.length;
                    if(name.equals("word/document.xml"))xml=data;
                    if(name.equals("[Content_Types].xml"))contentType=new String(data,StandardCharsets.UTF_8).contains("wordprocessingml.document.main+xml");
                }
                if(total>10*MAX_BYTES)throw bad("UNSAFE_ARCHIVE","Expanded archive exceeds limit");
                if(zip.read()!=-1)throw bad("UNSAFE_ARCHIVE","Archive entry exceeds limit");
            }
        }
        if(xml==null||!contentType)throw bad("FILE_SIGNATURE","Invalid DOCX package");
        var factory=XMLInputFactory.newFactory();factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);factory.setProperty("javax.xml.stream.isSupportingExternalEntities",false);
        var reader=factory.createXMLStreamReader(new ByteArrayInputStream(xml));StringBuilder text=new StringBuilder();boolean inText=false,inRow=false,styled=false;int cell=0;
        try{while(reader.hasNext()){
            int event=reader.next();
            if(event==XMLStreamConstants.DTD||event==XMLStreamConstants.ENTITY_REFERENCE)throw bad("UNSAFE_XML","Entities are forbidden");
            if(event==XMLStreamConstants.START_ELEMENT){String name=reader.getLocalName();if(name.equals("t"))inText=true;
                // Structure is kept as text: "# " headings, "• " list items and "a | b" table rows.
                if(name.equals("tr")){text.append('\n');inRow=true;cell=0;}
                if(name.equals("tc")&&cell++>0)text.append(" |");
                if(name.equals("p")){text.append(inRow?' ':'\n');styled=false;}
                if(name.equals("pStyle")&&!inRow){
                    String style=attribute(reader,"val");
                    if(style.matches("(?i)title|heading ?[1-6]")){text.append("#".repeat(style.equalsIgnoreCase("title")?1:style.charAt(style.length()-1)-'0')).append(' ');styled=true;}
                }
                if(name.equals("numPr")&&!inRow&&!styled)text.append("• ");
                if(name.equals("tab"))text.append(' ');}
            if(event==XMLStreamConstants.CHARACTERS&&inText)text.append(reader.getText());
            if(event==XMLStreamConstants.END_ELEMENT&&reader.getLocalName().equals("t"))inText=false;
            if(event==XMLStreamConstants.END_ELEMENT&&reader.getLocalName().equals("tr"))inRow=false;
            if(text.length()>MAX_TEXT)throw bad("DOCUMENT_TEXT","Extracted text exceeds limit");
        }}finally{reader.close();}
        // DOCX pagination depends on the renderer; never invent page numbers.
        return List.of(new Page(null,text.toString()));
    }
    private static String attribute(XMLStreamReader reader,String name){
        for(int i=0;i<reader.getAttributeCount();i++)if(reader.getAttributeLocalName(i).equals(name))return reader.getAttributeValue(i);
        return "";
    }
    private void validateRelationships(byte[] xml)throws XMLStreamException {
        var factory=XMLInputFactory.newFactory();factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);factory.setProperty("javax.xml.stream.isSupportingExternalEntities",false);
        var reader=factory.createXMLStreamReader(new ByteArrayInputStream(xml));
        try{while(reader.hasNext()){
            int event=reader.next();
            if(event==XMLStreamConstants.DTD||event==XMLStreamConstants.ENTITY_REFERENCE)throw bad("UNSAFE_XML","Entities are forbidden");
            if(event==XMLStreamConstants.START_ELEMENT&&reader.getLocalName().equals("Relationship")){
                String mode=reader.getAttributeValue(null,"TargetMode");String target=reader.getAttributeValue(null,"Target");
                if("External".equalsIgnoreCase(mode)||(target!=null&&(target.contains(":")||target.startsWith("//"))))throw bad("UNSAFE_DOCX","External relationships are not allowed");
            }
        }}finally{reader.close();}
    }
    private String utf8(byte[] bytes)throws CharacterCodingException{
        String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        if(text.chars().anyMatch(c->c<32&&c!='\n'&&c!='\r'&&c!='\t'))throw bad("FILE_SIGNATURE","Text contains binary control characters");
        if(text.startsWith("%PDF-")||text.startsWith("PK"))throw bad("FILE_SIGNATURE","Binary content is not a text document");
        return text;
    }
    public static String checksum(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    static ApiProblem bad(String code,String message){return new ApiProblem(422,code,message);}
}
