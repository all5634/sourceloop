package dev.sourceloop.persistence;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import dev.sourceloop.rag.ChatResult;
import dev.sourceloop.rag.ConversationView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 会话回看。
 *
 * 引用是按库里的记录重建的，不重新核验 —— 历史记录应当反映「当时判定为通过」的事实，
 * 而不是用今天的规则重算一遍。
 */
@Repository
public class ConversationRepository {

    private static final int MAX_LIMIT = 100;

    private final JdbcClient jdbc;

    public ConversationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<ConversationView.Summary> list(int limit) {
        int capped = Math.min(Math.max(limit, 1), MAX_LIMIT);

        return jdbc.sql("""
                SELECT c.id, c.title, c.created_at,
                       (SELECT COUNT(*) FROM messages m WHERE m.conversation_id = c.id) AS message_count
                  FROM conversations c
                 ORDER BY c.id DESC
                 LIMIT ?
                """)
                .param(capped)
                .query((rs, rowNum) -> new ConversationView.Summary(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("created_at"),
                        rs.getInt("message_count")))
                .list();
    }

    public Optional<ConversationView> find(long id) {
        List<MessageRow> rows = jdbc.sql("""
                SELECT m.id, m.role, m.content, m.created_at,
                       a.id AS answer_id, COALESCE(a.refused, 0) AS refused
                  FROM messages m
                  LEFT JOIN answers a ON a.message_id = m.id
                 WHERE m.conversation_id = ?
                 ORDER BY m.id
                """)
                .param(id)
                .query((rs, rowNum) -> {
                    // sqlite-jdbc 的 getObject 对小整数返回 Integer，不能直接转 Long
                    long rawAnswerId = rs.getLong("answer_id");
                    Long answerId = rs.wasNull() ? null : rawAnswerId;

                    return new MessageRow(
                            rs.getLong("id"),
                            rs.getString("role"),
                            rs.getString("content"),
                            rs.getString("created_at"),
                            answerId,
                            rs.getInt("refused") == 1);
                })
                .list();

        if (rows.isEmpty()) {
            return jdbc.sql("SELECT id, title, created_at FROM conversations WHERE id = ?")
                    .param(id)
                    .query((rs, rowNum) -> new ConversationView(
                            rs.getLong("id"), rs.getString("title"), rs.getString("created_at"), List.of()))
                    .list()
                    .stream()
                    .findFirst();
        }

        List<ConversationView.Message> messages = new ArrayList<>();
        for (MessageRow row : rows) {
            List<ChatResult.Claim> claims = row.answerId() == null
                    ? List.of()
                    : loadClaims(row.answerId());
            messages.add(new ConversationView.Message(
                    row.id(), row.role(), row.content(), row.createdAt(), row.refused(), claims));
        }

        return jdbc.sql("SELECT id, title, created_at FROM conversations WHERE id = ?")
                .param(id)
                .query((rs, rowNum) -> new ConversationView(
                        rs.getLong("id"), rs.getString("title"), rs.getString("created_at"), messages))
                .list()
                .stream()
                .findFirst();
    }

    private List<ChatResult.Claim> loadClaims(long answerId) {
        record Row(long claimIndex, String text, boolean supported, ChatResult.Citation citation) {
        }

        List<Row> rows = jdbc.sql("""
                SELECT cl.claim_index, cl.text, cl.supported,
                       ci.chunk_id, ci.quote, ci.verified, ci.verify_note,
                       c.content AS chunk_content, c.start_offset, c.end_offset,
                       d.id AS document_id, d.title, d.url
                  FROM claims cl
                  LEFT JOIN citations ci ON ci.claim_id = cl.id
                  LEFT JOIN chunks c     ON c.id = ci.chunk_id
                  LEFT JOIN documents d  ON d.id = c.document_id
                 WHERE cl.answer_id = ?
                 ORDER BY cl.claim_index, ci.id
                """)
                .param(answerId)
                .query((rs, rowNum) -> {
                    Object chunkId = rs.getObject("chunk_id");
                    ChatResult.Citation citation = null;

                    if (chunkId != null) {
                        citation = new ChatResult.Citation(
                                rs.getLong("chunk_id"),
                                rs.getLong("document_id"),
                                rs.getString("title"),
                                rs.getString("url"),
                                rs.getString("quote"),
                                rs.getInt("verified") == 1,
                                rs.getString("verify_note"),
                                rs.getString("chunk_content"),
                                rs.getInt("start_offset"),
                                rs.getInt("end_offset"));
                    }

                    return new Row(
                            rs.getInt("claim_index"),
                            rs.getString("text"),
                            rs.getInt("supported") == 1,
                            citation);
                })
                .list();

        Map<Long, ChatResult.Claim> grouped = new LinkedHashMap<>();
        for (Row row : rows) {
            ChatResult.Claim claim = grouped.computeIfAbsent(row.claimIndex(), index ->
                    new ChatResult.Claim(index.intValue(), row.text(), row.supported(), new ArrayList<>()));

            if (row.citation() != null) {
                claim.citations().add(row.citation());
            }
        }

        return new ArrayList<>(grouped.values());
    }

    private record MessageRow(
            long id,
            String role,
            String content,
            String createdAt,
            Long answerId,
            boolean refused) {
    }
}
