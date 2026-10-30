package dev.sourceloop.persistence;

import dev.sourceloop.document.Document;
import dev.sourceloop.document.DocumentSummary;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class DocumentRepository {

    private static final String COLUMNS = """
            id, title, url, canonical_url, source_type, content, content_hash,
            lang, char_count, status, fetched_at, created_at
            """;

    private final JdbcClient jdbc;

    public DocumentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record NewDocument(
            String title,
            String url,
            String canonicalUrl,
            String sourceType,
            String content,
            String contentHash,
            String lang,
            int charCount,
            String fetchedAt) {
    }

    public Optional<Document> findById(long id) {
        return first(jdbc.sql("SELECT " + COLUMNS + " FROM documents WHERE id = ?")
                .param(id)
                .query(DocumentRepository::mapDocument)
                .list());
    }

    public Optional<Document> findByContentHash(String contentHash) {
        return first(jdbc.sql("SELECT " + COLUMNS + " FROM documents WHERE content_hash = ?")
                .param(contentHash)
                .query(DocumentRepository::mapDocument)
                .list());
    }

    public Optional<Document> findByCanonicalUrl(String canonicalUrl) {
        return first(jdbc.sql("SELECT " + COLUMNS + " FROM documents WHERE canonical_url = ?")
                .param(canonicalUrl)
                .query(DocumentRepository::mapDocument)
                .list());
    }

    public long insert(NewDocument document) {
        jdbc.sql("""
                INSERT INTO documents
                    (title, url, canonical_url, source_type, content, content_hash, lang, char_count, status, fetched_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ready', ?)
                """)
                .params(
                        document.title(),
                        document.url(),
                        document.canonicalUrl(),
                        document.sourceType(),
                        document.content(),
                        document.contentHash(),
                        document.lang(),
                        document.charCount(),
                        document.fetchedAt())
                .update();

        return jdbc.sql("SELECT last_insert_rowid()").query(Long.class).single();
    }

    /** 同一 URL 内容更新时覆盖，而不是新增一条。 */
    public void updateContent(long id, NewDocument document) {
        jdbc.sql("""
                UPDATE documents
                   SET title = ?, content = ?, content_hash = ?, char_count = ?,
                       fetched_at = ?, status = 'ready', error = NULL
                 WHERE id = ?
                """)
                .params(
                        document.title(),
                        document.content(),
                        document.contentHash(),
                        document.charCount(),
                        document.fetchedAt(),
                        id)
                .update();
    }

    public List<DocumentSummary> list(int limit, Long beforeId) {
        StringBuilder sql = new StringBuilder("""
                SELECT d.id, d.title, d.url, d.created_at, d.char_count,
                       (SELECT COUNT(*) FROM chunks c WHERE c.document_id = d.id) AS chunk_count
                  FROM documents d
                """);

        if (beforeId != null) {
            sql.append(" WHERE d.id < :beforeId");
        }
        sql.append(" ORDER BY d.id DESC LIMIT :limit");

        JdbcClient.StatementSpec spec = jdbc.sql(sql.toString()).param("limit", limit);
        if (beforeId != null) {
            spec = spec.param("beforeId", beforeId);
        }

        return spec.query(DocumentRepository::mapSummary).list();
    }

    public boolean deleteById(long id) {
        return jdbc.sql("DELETE FROM documents WHERE id = ?").param(id).update() > 0;
    }

    public long count() {
        return jdbc.sql("SELECT COUNT(*) FROM documents").query(Long.class).single();
    }

    private static Optional<Document> first(List<Document> documents) {
        return documents.isEmpty() ? Optional.empty() : Optional.of(documents.getFirst());
    }

    private static Document mapDocument(ResultSet rs, int rowNum) throws SQLException {
        return new Document(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("url"),
                rs.getString("canonical_url"),
                rs.getString("source_type"),
                rs.getString("content"),
                rs.getString("content_hash"),
                rs.getString("lang"),
                rs.getInt("char_count"),
                rs.getString("status"),
                rs.getString("fetched_at"),
                rs.getString("created_at"));
    }

    private static DocumentSummary mapSummary(ResultSet rs, int rowNum) throws SQLException {
        return new DocumentSummary(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("url"),
                rs.getString("created_at"),
                rs.getInt("char_count"),
                rs.getInt("chunk_count"));
    }
}
