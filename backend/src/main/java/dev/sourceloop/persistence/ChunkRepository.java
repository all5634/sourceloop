package dev.sourceloop.persistence;

import dev.sourceloop.document.ChunkDraft;
import dev.sourceloop.retrieval.RetrievalHit;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ChunkRepository {

    /** BM25 是 SQLite 内置的排序函数，返回负数，越小越相关。 */
    public static final String SCORE_KIND = "bm25";

    private final JdbcClient jdbc;

    public ChunkRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void deleteByDocumentId(long documentId) {
        jdbc.sql("DELETE FROM chunks WHERE document_id = ?").param(documentId).update();
    }

    public void insert(long documentId, ChunkDraft draft, String tokens, int tokenCount) {
        jdbc.sql("""
                INSERT INTO chunks
                    (document_id, chunk_index, content, content_tokens, start_offset, end_offset, token_count)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """)
                .params(
                        documentId,
                        draft.index(),
                        draft.content(),
                        tokens,
                        draft.startOffset(),
                        draft.endOffset(),
                        tokenCount)
                .update();
    }

    /**
     * FTS5 检索。chunks_fts 是 external content 表，rowid 即 chunks.id，
     * 所以这里 join 回 chunks 拿原文，再 join documents 拿标题和 URL。
     */
    public List<RetrievalHit> search(String matchExpression, int limit) {
        return jdbc.sql("""
                SELECT c.id          AS chunk_id,
                       c.document_id AS document_id,
                       c.content     AS content,
                       c.start_offset AS start_offset,
                       c.end_offset   AS end_offset,
                       d.title       AS title,
                       d.url         AS url,
                       bm25(chunks_fts) AS score
                  FROM chunks_fts
                  JOIN chunks c    ON c.id = chunks_fts.rowid
                  JOIN documents d ON d.id = c.document_id
                 WHERE chunks_fts MATCH ?
                 ORDER BY score
                 LIMIT ?
                """)
                .params(matchExpression, limit)
                .query((rs, rowNum) -> new RetrievalHit(
                        rs.getLong("chunk_id"),
                        rs.getLong("document_id"),
                        rs.getString("title"),
                        rs.getString("url"),
                        rs.getString("content"),
                        rs.getInt("start_offset"),
                        rs.getInt("end_offset"),
                        rowNum + 1,
                        rs.getDouble("score"),
                        SCORE_KIND))
                .list();
    }

    public int countByDocumentId(long documentId) {
        return jdbc.sql("SELECT COUNT(*) FROM chunks WHERE document_id = ?")
                .param(documentId)
                .query(Integer.class)
                .single();
    }
}
