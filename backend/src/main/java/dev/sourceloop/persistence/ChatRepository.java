package dev.sourceloop.persistence;

import java.util.List;

import dev.sourceloop.retrieval.RetrievalHit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ChatRepository {

    private final JdbcClient jdbc;

    public ChatRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long createConversation(String title) {
        jdbc.sql("INSERT INTO conversations (title) VALUES (?)").param(title).update();
        return jdbc.sql("SELECT last_insert_rowid()").query(Long.class).single();
    }

    public long insertMessage(long conversationId, String role, String content) {
        jdbc.sql("INSERT INTO messages (conversation_id, role, content) VALUES (?, ?, ?)")
                .params(conversationId, role, content)
                .update();
        return jdbc.sql("SELECT last_insert_rowid()").query(Long.class).single();
    }

    public long insertAnswer(
            long messageId,
            String model,
            String promptVersion,
            String retriever,
            int topK,
            Integer tokensIn,
            Integer tokensOut,
            long latencyMs,
            boolean refused) {

        jdbc.sql("""
                INSERT INTO answers
                    (message_id, model, prompt_version, retriever, top_k, tokens_in, tokens_out, latency_ms, refused)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(messageId, model, promptVersion, retriever, topK, tokensIn, tokensOut,
                        latencyMs, refused ? 1 : 0)
                .update();

        return jdbc.sql("SELECT last_insert_rowid()").query(Long.class).single();
    }

    public void insertRetrievalRecords(long answerId, String retriever, List<RetrievalHit> hits) {
        for (RetrievalHit hit : hits) {
            jdbc.sql("""
                    INSERT INTO retrieval_records (answer_id, chunk_id, retriever, rank, score, score_kind)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """)
                    .params(answerId, hit.chunkId(), retriever, hit.rank(), hit.score(), hit.scoreKind())
                    .update();
        }
    }
}
