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
    @Test void invalidEmbeddingValuesCannotBeStored(){for(float[] vector:List.of(new float[0],new float[]{0,0},new float[]{Float.NaN},new float[]{Float.POSITIVE_INFINITY}))assertThrows(ApiProblem.class,()->DocumentEmbeddings.literal(vector));}
}
