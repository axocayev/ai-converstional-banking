package com.minibank.ai.knowledge.documents;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import com.minibank.foundation.ApiProblem;
import static com.minibank.ai.knowledge.documents.Documents.*;

@Repository
public class DocumentRepository {
    private final JdbcTemplate jdbc;private final TransactionTemplate tx;
    public DocumentRepository(JdbcTemplate jdbc,PlatformTransactionManager manager){this.jdbc=jdbc;this.tx=new TransactionTemplate(manager);}
    public record Snapshot(Document document,List<Chunk> chunks) {}
    public Document publish(UUID id,Integer expected,Metadata metadata,String checksum,List<Chunk> chunks,Index index,String actor){
        return tx.execute(status->{
            if(expected==null)jdbc.update("INSERT INTO knowledge_documents(id,current_version) VALUES (?,0)",id);
            var versions=jdbc.queryForList("SELECT current_version FROM knowledge_documents WHERE id=? FOR UPDATE",Integer.class,id);
            if(versions.isEmpty())throw missing();
            int current=versions.getFirst();
            if(expected!=null&&current!=expected)throw new ApiProblem(409,"VERSION_CONFLICT","Document changed; reload before replacing or reindexing");
            int version=current+1;
            jdbc.update("INSERT INTO knowledge_versions(document_id,version,title,classification,effective_date,required_permissions,checksum,model,dimension,chunk_count) VALUES (?,?,?,?,?,CAST(? AS text[]),?,?,?,?)",id,version,metadata.title(),metadata.classification().name(),metadata.effectiveDate(),array(metadata.requiredPermissions()),checksum,index.model(),index.dimension(),chunks.size());
            for(int i=0;i<chunks.size();i++){
                var chunk=chunks.get(i);float[] vector=index.vectors().get(i);
                if(vector.length!=index.dimension())throw new ApiProblem(503,"EMBEDDING_DIMENSION","Inconsistent embedding dimensions");
                jdbc.update("INSERT INTO knowledge_chunks(document_id,version,ordinal,page,section,content,checksum,embedding,dimension) VALUES (?,?,?,?,?,?,?,CAST(? AS public.vector),?)",id,version,chunk.ordinal(),chunk.page(),chunk.section(),chunk.text(),chunk.checksum(),DocumentEmbeddings.literal(vector),index.dimension());
            }
            jdbc.update("UPDATE knowledge_documents SET current_version=? WHERE id=?",version,id);
            audit(id,version,"PUBLISHED",actor);
            return get(id);
        });
    }
    public Document get(UUID id){var results=jdbc.query("SELECT v.* FROM knowledge_documents d JOIN knowledge_versions v ON v.document_id=d.id AND v.version=d.current_version WHERE d.id=?",this::map,id);if(results.isEmpty())throw missing();return results.getFirst();}
    public List<Document> list(){return jdbc.query("SELECT v.* FROM knowledge_documents d JOIN knowledge_versions v ON v.document_id=d.id AND v.version=d.current_version ORDER BY v.created_at DESC LIMIT 100",this::map);}
    public List<Document> versions(UUID id){get(id);return jdbc.query("SELECT * FROM knowledge_versions WHERE document_id=? ORDER BY version DESC",this::map,id);}
    public Snapshot snapshot(UUID id){return tx.execute(status->{if(jdbc.queryForList("SELECT current_version FROM knowledge_documents WHERE id=? FOR SHARE",Integer.class,id).isEmpty())throw missing();var document=get(id);return new Snapshot(document,jdbc.query("SELECT ordinal,page,section,content,checksum FROM knowledge_chunks WHERE document_id=? AND version=? ORDER BY ordinal",(rs,n)->new Chunk(rs.getInt(1),(Integer)rs.getObject(2),rs.getString(3),rs.getString(4),rs.getString(5)),id,document.version()));});}
    public void delete(UUID id,String actor){tx.executeWithoutResult(status->{var document=get(id);jdbc.update("DELETE FROM knowledge_documents WHERE id=?",id);audit(id,document.version(),"DELETED",actor);});}
    public List<Snippet> search(Query query,DocumentAccess access,String model,float[] embedding){
        String vector=DocumentEmbeddings.literal(embedding);
        // MATERIALIZED is a security boundary: unauthorized/version-inactive text never reaches ranking or callers.
        String sql="""
            WITH allowed AS MATERIALIZED (
              SELECT c.*,v.title,v.classification,v.effective_date
              FROM knowledge_chunks c JOIN knowledge_versions v ON (v.document_id=c.document_id AND v.version=c.version)
              JOIN knowledge_documents d ON d.id=v.document_id AND d.current_version=v.version
              WHERE v.classification=ANY(CAST(? AS text[])) AND v.required_permissions <@ CAST(? AS text[])
                AND v.effective_date <= CURRENT_DATE AND v.model=? AND v.dimension=? AND c.dimension=?
            ), scored AS (
              SELECT *,1-(embedding OPERATOR(public.<=>) CAST(? AS public.vector)) AS similarity,
                ts_rank_cd(search_text,plainto_tsquery('simple',?)) AS keyword_score FROM allowed
            )
            SELECT *,similarity + CASE WHEN ? THEN 0.2*keyword_score/(1+keyword_score) ELSE 0 END AS rank_score
            FROM scored ORDER BY rank_score DESC,document_id,ordinal LIMIT ?
            """;
        return jdbc.query(sql,(rs,n)->new Snippet(rs.getObject("document_id",UUID.class),rs.getInt("version"),rs.getString("title"),(Integer)rs.getObject("page"),rs.getString("section"),Classification.valueOf(rs.getString("classification")),rs.getObject("effective_date",LocalDate.class),rs.getString("checksum"),rs.getString("content"),rs.getDouble("similarity"),rs.getDouble("keyword_score"),rs.getDouble("rank_score")),array(access.classifications()),array(access.permissions()),model,embedding.length,embedding.length,vector,query.text(),query.hybrid(),query.limit());
    }
    private Document map(ResultSet rs,int n)throws SQLException{return new Document(rs.getObject("document_id",UUID.class),rs.getInt("version"),rs.getString("title"),Classification.valueOf(rs.getString("classification")),rs.getObject("effective_date",LocalDate.class),Set.of((String[])rs.getArray("required_permissions").getArray()),rs.getString("checksum"),rs.getString("model"),rs.getInt("dimension"),rs.getInt("chunk_count"),rs.getTimestamp("created_at").toInstant());}
    private void audit(UUID id,int version,String action,String actor){jdbc.update("INSERT INTO knowledge_audit(id,document_id,version,action,actor_subject) VALUES (?,?,?,?,?)",UUID.randomUUID(),id,version,action,actor);}
    static String array(Set<String> values){return "{"+String.join(",",values)+"}";}
    private ApiProblem missing(){return new ApiProblem(404,"DOCUMENT_NOT_FOUND","Document not found");}
}
