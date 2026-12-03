package com.minibank.ai.knowledge.documents;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import com.minibank.foundation.ApiProblem;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.minibank.ai.knowledge.documents.Documents.*;

class DocumentParsingTest {
    final ContentScanner scanner=mock(ContentScanner.class);final SafeDocumentParser parser=new SafeDocumentParser(scanner);
    @Test void validatesExtensionMimeSizeAndBinaryTextBeforeIndexing(){
        for(String[] file:List.of(new String[]{"x.exe","text/plain"},new String[]{"x.pdf","text/plain"},new String[]{"../x.md","text/markdown"}))
            assertThrows(ApiProblem.class,()->parser.parse(file[0],file[1],"data".getBytes()));
        assertThrows(ApiProblem.class,()->parser.parse("x.txt","text/plain",new byte[SafeDocumentParser.MAX_BYTES+1]));
        assertThrows(ApiProblem.class,()->parser.parse("x.txt","text/plain",new byte[]{0,1,2}));
        assertThrows(ApiProblem.class,()->parser.parse("x.txt","text/plain",new byte[]{(byte)0xFF}));
        assertThrows(ApiProblem.class,()->parser.parse("x.pdf","application/pdf","fake pdf".getBytes()));
    }
    @Test void scannerMustApproveExactBytesAndCannotBeBypassed(){
        byte[] bytes="hello".getBytes();doThrow(new ApiProblem(503,"SCAN","unavailable")).when(scanner).requireClean(bytes);
        assertThrows(ApiProblem.class,()->parser.parse("x.md","text/markdown",bytes));verify(scanner).requireClean(bytes);
    }
    @Test void pdfRetainsActualPageReferences()throws Exception{
        var out=new ByteArrayOutputStream();try(var pdf=new PDDocument()){
            for(String text:List.of("First page policy","Second page policy")){var page=new PDPage();pdf.addPage(page);try(var stream=new PDPageContentStream(pdf,page)){stream.beginText();stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);stream.newLineAtOffset(40,700);stream.showText(text);stream.endText();}}
            pdf.save(out);
        }
        var pages=parser.parse("guide.pdf","application/pdf",out.toByteArray());assertEquals(2,pages.size());assertEquals(2,pages.get(1).number());assertTrue(pages.get(1).text().contains("Second page"));
    }
    byte[] docx(String text,String extraName,String extra)throws Exception{
        var out=new ByteArrayOutputStream();try(var zip=new ZipOutputStream(out)){
            for(var entry:Map.of("[Content_Types].xml","<Types>wordprocessingml.document.main+xml</Types>","word/document.xml",text,extraName,extra).entrySet()){
                zip.putNextEntry(new ZipEntry(entry.getKey()));zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            }
        }return out.toByteArray();
    }
    @Test void docxParsesTextWithoutInventedPagination()throws Exception{
        var bytes=docx("<w:document xmlns:w='urn:w'><w:p><w:r><w:t>Bank policy</w:t></w:r></w:p></w:document>","docProps/core.xml","<x/>");
        var pages=parser.parse("guide.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document",bytes);assertNull(pages.getFirst().number());assertTrue(pages.getFirst().text().contains("Bank policy"));
    }
    @Test void rejectsDocxEntitiesExternalLinksEmbeddedObjectsAndZipBombs()throws Exception{
        String mime="application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        for(byte[] bytes:List.of(docx("<!DOCTYPE x [<!ENTITY secret SYSTEM 'file:///etc/passwd'>]><x>&secret;</x>","x","x"),docx("<x/>","word/_rels/document.xml.rels","<Relationship TargetMode='External' Target='http://invalid'/>"),docx("<x/>","word/embeddings/evil.bin","data"),docx("<x/>","huge","x".repeat(SafeDocumentParser.MAX_BYTES+2))))
            assertThrows(ApiProblem.class,()->parser.parse("x.docx",mime,bytes));
    }
    @Test void overlappingChunksRetainSectionsPagesAndChecksums(){
        var result=new DocumentChunker().split(List.of(new Page(3,"# Payments\n"+"sample text ".repeat(160)+"\n# Deposits\nTerms")));
        assertTrue(result.size()>2);assertEquals(3,result.getFirst().page());assertEquals("Payments",result.getFirst().section());assertEquals("Deposits",result.getLast().section());
        assertEquals(64,result.getFirst().checksum().length());assertTrue(result.stream().allMatch(c->c.text().length()<=1200));
        assertTrue(result.getFirst().text().contains(result.get(1).text().substring(0,100)));
    }
    @Test void chunksKeepHeadingsAndEndAtCompleteSentences(){
        String text="Ani kredit [1, 2]\n"+"Kredit müştərilər üçün nəzərdə tutulur və onlayn verilir. ".repeat(30)+"\nSahibkar krediti\nMaksimum müddət 36 aydır.";
        var chunks=new DocumentChunker().split(List.of(new Page(1,text)));
        assertTrue(chunks.size()>2);assertTrue(chunks.stream().allMatch(c->c.text().endsWith(".")));
        assertEquals("Ani kredit [1, 2]",chunks.get(1).section());assertEquals("Sahibkar krediti",chunks.getLast().section());
    }
    @Test void markdownSubheadingsKeepTheirParent(){
        var chunks=new DocumentChunker().split(List.of(new Page(null,"# Ani kredit\n## Şərtlər\nMüddət 24 ay.\n# Sahibkar krediti\n## Şərtlər\nMüddət 36 ay.")));
        assertEquals(List.of("Ani kredit › Şərtlər","Sahibkar krediti › Şərtlər"),chunks.stream().map(Chunk::section).toList());
    }
    @Test void reindexingRebuildsTextFromOlderOverlappingChunksExactly(){
        var sentences=new StringBuilder("Ani kredit\n");for(int i=0;i<80;i++)sentences.append("Bənd nömrə ").append(i).append(" kredit şərtlərini izah edir.\n");
        String text=sentences.toString().strip();var old=new ArrayList<Chunk>();
        for(int start=0;start<text.length();start+=1020){int end=Math.min(start+1200,text.length());old.add(new Chunk(old.size(),1,"",text.substring(start,end).strip(),""));if(end==text.length())break;}
        assertEquals(text.replaceAll("\\s+"," "),DocumentChunker.rejoin(old).getFirst().text().replaceAll("\\s+"," "));
        var once=new DocumentChunker().split(DocumentChunker.rejoin(old));assertEquals(once,new DocumentChunker().split(DocumentChunker.rejoin(once)));
    }
    @Test void wordHeadingsListsAndTablesKeepTheirStructure()throws Exception{
        var bytes=docx("<w:document xmlns:w='urn:w'><w:p><w:pPr><w:pStyle w:val='Heading1'/></w:pPr><w:r><w:t>Ani kredit</w:t></w:r></w:p><w:p><w:pPr><w:numPr/></w:pPr><w:r><w:t>Girovsuz</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>Müddət</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>24 ay</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:document>","x","x");
        String text=parser.parse("x.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document",bytes).getFirst().text().replaceAll("\\h+"," ");
        assertTrue(text.contains("# Ani kredit\n"),text);assertTrue(text.contains("• Girovsuz"),text);assertTrue(text.contains("Müddət | 24 ay"),text);
    }
    @Test void invalidEmbeddingValuesCannotBeStored(){for(float[] vector:List.of(new float[0],new float[]{0,0},new float[]{Float.NaN},new float[]{Float.POSITIVE_INFINITY}))assertThrows(ApiProblem.class,()->DocumentEmbeddings.literal(vector));}
}
