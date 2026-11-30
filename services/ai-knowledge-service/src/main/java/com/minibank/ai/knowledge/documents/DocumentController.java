package com.minibank.ai.knowledge.documents;

import java.io.IOException;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import com.minibank.foundation.ApiProblem;
import static com.minibank.ai.knowledge.documents.Documents.*;

@RestController
@RequestMapping("/api/v1/knowledge")
public class DocumentController {
    private final DocumentService service;
    public DocumentController(DocumentService service){this.service=service;}
    @PostMapping(value="/documents",consumes="multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    Document upload(@AuthenticationPrincipal Jwt jwt,@RequestPart("metadata") @Valid Metadata metadata,@RequestPart("file") MultipartFile file)throws IOException{
        return service.ingest(jwt,null,null,metadata,file.getOriginalFilename(),file.getContentType(),bytes(file));
    }
    @PostMapping(value="/documents/{id}/versions",consumes="multipart/form-data")
    Document replace(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestParam @Min(1) int expectedVersion,@RequestPart("metadata") @Valid Metadata metadata,@RequestPart("file") MultipartFile file)throws IOException{
        return service.ingest(jwt,id,expectedVersion,metadata,file.getOriginalFilename(),file.getContentType(),bytes(file));
    }
    public record Reindex(@Min(1) int expectedVersion) {}
    @PostMapping("/documents/{id}/reindex")
    Document reindex(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id,@RequestBody @Valid Reindex request){return service.reindex(jwt,id,request.expectedVersion());}
    @DeleteMapping("/documents/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){service.delete(jwt,id);}
    @GetMapping("/documents") List<Document> list(@AuthenticationPrincipal Jwt jwt){return service.list(jwt);}
    @GetMapping("/documents/{id}") Document get(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return service.get(jwt,id);}
    @GetMapping("/documents/{id}/versions") List<Document> versions(@AuthenticationPrincipal Jwt jwt,@PathVariable UUID id){return service.versions(jwt,id);}
    @PostMapping("/query") List<Snippet> query(@AuthenticationPrincipal Jwt jwt,@RequestBody @Valid Query query){return service.query(jwt,query);}
    private byte[] bytes(MultipartFile file)throws IOException{if(file.getSize()>SafeDocumentParser.MAX_BYTES)throw new ApiProblem(413,"FILE_SIZE","Upload exceeds 5 MiB");return file.getInputStream().readNBytes(SafeDocumentParser.MAX_BYTES+1);}
}
