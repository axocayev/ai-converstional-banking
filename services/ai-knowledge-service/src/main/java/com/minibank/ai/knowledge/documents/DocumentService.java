package com.minibank.ai.knowledge.documents;

import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;
import org.springframework.security.oauth2.jwt.Jwt;
import com.minibank.foundation.ApiProblem;
import static com.minibank.ai.knowledge.documents.Documents.*;

@Service
public class DocumentService {
    private final SafeDocumentParser parser;private final DocumentChunker chunker;private final DocumentEmbeddings embeddings;private final DocumentRepository repository;
    private final Semaphore indexing=new Semaphore(1);
    public DocumentService(SafeDocumentParser parser,DocumentChunker chunker,DocumentEmbeddings embeddings,DocumentRepository repository){this.parser=parser;this.chunker=chunker;this.embeddings=embeddings;this.repository=repository;}
    public Document ingest(Jwt jwt,UUID id,Integer expected,Metadata metadata,String filename,String mime,byte[] bytes){
        DocumentAccess.admin(jwt);
        if(!indexing.tryAcquire())throw new ApiProblem(429,"INGESTION_BUSY","Another document is being indexed; retry later");
        try{var chunks=chunker.split(parser.parse(filename,mime,bytes));var index=embeddings.index(chunks);return repository.publish(id==null?UUID.randomUUID():id,expected,metadata,SafeDocumentParser.checksum(bytes),chunks,index,jwt.getSubject());}
        finally{indexing.release();}
    }
    public Document reindex(Jwt jwt,UUID id,int expected){
        DocumentAccess.admin(jwt);
        if(!indexing.tryAcquire())throw new ApiProblem(429,"INGESTION_BUSY","Another document is being indexed; retry later");
        try{var snapshot=repository.snapshot(id);var doc=snapshot.document();if(doc.version()!=expected)throw new ApiProblem(409,"VERSION_CONFLICT","Document version changed");
            var chunks=chunker.split(DocumentChunker.rejoin(snapshot.chunks()));var index=embeddings.index(chunks);return repository.publish(id,expected,new Metadata(doc.title(),doc.classification(),doc.effectiveDate(),doc.requiredPermissions()),doc.checksum(),chunks,index,jwt.getSubject());
        }finally{indexing.release();}
    }
    public List<Snippet> query(Jwt jwt,Query query){var access=DocumentAccess.reader(jwt);return repository.search(query,access,embeddings.modelId(),embeddings.query(query.text()));}
    public List<Document> list(Jwt jwt){DocumentAccess.admin(jwt);return repository.list();}
    public Document get(Jwt jwt,UUID id){DocumentAccess.admin(jwt);return repository.get(id);}
    public List<Document> versions(Jwt jwt,UUID id){DocumentAccess.admin(jwt);return repository.versions(id);}
    public void delete(Jwt jwt,UUID id){DocumentAccess.admin(jwt);repository.delete(id,jwt.getSubject());}
}
