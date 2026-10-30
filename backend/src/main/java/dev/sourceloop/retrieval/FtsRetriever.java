package dev.sourceloop.retrieval;

import java.util.List;

import dev.sourceloop.document.ChineseTokenizer;
import dev.sourceloop.persistence.ChunkRepository;
import org.springframework.stereotype.Component;

@Component
public class FtsRetriever implements Retriever {

    public static final int MAX_TOP_K = 50;

    private final ChunkRepository chunks;
    private final ChineseTokenizer tokenizer;

    public FtsRetriever(ChunkRepository chunks, ChineseTokenizer tokenizer) {
        this.chunks = chunks;
        this.tokenizer = tokenizer;
    }

    @Override
    public String name() {
        return "fts";
    }

    @Override
    public List<RetrievalHit> search(String query, int topK) {
        String expression = tokenizer.matchExpression(query);
        if (expression.isBlank()) {
            return List.of();
        }
        int limit = Math.min(Math.max(topK, 1), MAX_TOP_K);
        return chunks.search(expression, limit);
    }
}
