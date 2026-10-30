package dev.sourceloop.persistence;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** claims 与 citations：引用核验的结果就是项目的核心数据，单独一个仓储。 */
@Repository
public class EvidenceRepository {

    private final JdbcClient jdbc;

    public EvidenceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long insertClaim(long answerId, int claimIndex, String text, boolean supported) {
        jdbc.sql("INSERT INTO claims (answer_id, claim_index, text, supported) VALUES (?, ?, ?, ?)")
                .params(answerId, claimIndex, text, supported ? 1 : 0)
                .update();
        return jdbc.sql("SELECT last_insert_rowid()").query(Long.class).single();
    }

    public void insertCitation(
            long claimId,
            long chunkId,
            String quote,
            boolean verified,
            String method,
            String note) {

        jdbc.sql("""
                INSERT INTO citations (claim_id, chunk_id, quote, verified, verify_method, verify_note)
                VALUES (?, ?, ?, ?, ?, ?)
                """)
                .params(claimId, chunkId, quote, verified ? 1 : 0, method, note)
                .update();
    }
}
