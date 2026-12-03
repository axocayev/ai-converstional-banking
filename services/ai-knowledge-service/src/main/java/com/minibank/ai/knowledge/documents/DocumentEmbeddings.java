package com.minibank.ai.knowledge.documents;

import java.util.*;
import dev.langchain4j.model.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.minibank.foundation.ApiProblem;
import static com.minibank.ai.knowledge.documents.Documents.*;

/** Model adapter: replacing the configured model requires rebuilding an index, never relabeling vectors. */
@Component
public class DocumentEmbeddings {
    private final EmbeddingModel model;private final String modelId;
    public DocumentEmbeddings(EmbeddingModel model,@Value("${AI_EMBED_MODEL:nomic-embed-text}") String modelId){this.model=model;this.modelId=modelId;}
    public String modelId(){return modelId;}
    public Index index(List<Chunk> chunks){
        var vectors=new ArrayList<float[]>();int dimension=0;
        for(var chunk:chunks){float[] vector=embed("search_document: "+(chunk.section().isBlank()||chunk.text().contains(chunk.section())?"":chunk.section()+"\n")+chunk.text());if(dimension!=0&&dimension!=vector.length)throw unavailable();dimension=vector.length;vectors.add(vector);}
        return new Index(modelId,dimension,List.copyOf(vectors));
    }
    public float[] query(String text){return embed("search_query: "+text);}
    private float[] embed(String text){
        try{var vector=model.embed(text).content().vector();literal(vector);return vector;}
        catch(Exception failure){throw unavailable();}
    }
    public static String literal(float[] vector){
        if(vector==null||vector.length==0||vector.length>16000)throw unavailable();
        var text=new StringJoiner(",","[","]");double norm=0;
        for(float value:vector){if(!Float.isFinite(value))throw unavailable();norm+=(double)value*value;text.add(Float.toString(value));}
        if(norm==0)throw unavailable();return text.toString();
    }
    private static ApiProblem unavailable(){return new ApiProblem(503,"EMBEDDING_UNAVAILABLE","Embedding model returned unavailable or incompatible vectors");}
}
