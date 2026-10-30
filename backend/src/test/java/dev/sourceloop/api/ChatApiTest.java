package dev.sourceloop.api;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * M3 验收：问答链路产出 claim 与 citation，引用经过子串核验，结果全部落库；
 * 资料里没有答案时拒答而不是编造。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:sqlite::memory:",
        "spring.datasource.hikari.maximum-pool-size=1"
})
class ChatApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void reset() {
        cleanDatabase(jdbc);
    }

    @Test
    void answersWithVerifiableCitations() throws Exception {
        seedDocument();

        mvc.perform(post("/api/chat/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(body("向量检索和 HNSW 是怎么工作的？")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refused").value(false))
                .andExpect(jsonPath("$.answer").isNotEmpty())
                .andExpect(jsonPath("$.claims").isNotEmpty())
                .andExpect(jsonPath("$.claims[0].supported").value(true))
                .andExpect(jsonPath("$.claims[0].citations[0].verified").value(true))
                .andExpect(jsonPath("$.claims[0].citations[0].quote").isNotEmpty())
                .andExpect(jsonPath("$.claims[0].citations[0].content").isNotEmpty())
                .andExpect(jsonPath("$.claims[0].citations[0].startOffset").isNumber())
                .andExpect(jsonPath("$.promptVersion").value("v1"))
                .andExpect(jsonPath("$.retriever").value("fts"));

        assertThat(count("SELECT COUNT(*) FROM answers WHERE refused = 0")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM citations WHERE verified = 1")).isGreaterThan(0);
        assertThat(count("SELECT COUNT(*) FROM retrieval_records")).isGreaterThan(0);
        assertThat(count("SELECT COUNT(*) FROM messages WHERE role = 'user'")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM messages WHERE role = 'assistant'")).isEqualTo(1);
    }

    @Test
    void refusesWhenNothingIsRetrieved() throws Exception {
        seedDocument();

        mvc.perform(post("/api/chat/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(body("烘焙面包的发酵温度是多少？")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refused").value(true))
                .andExpect(jsonPath("$.claims").isEmpty())
                .andExpect(jsonPath("$.retrieved").isEmpty());

        assertThat(count("SELECT COUNT(*) FROM answers WHERE refused = 1")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM citations")).isZero();
    }

    @Test
    void continuesAnExistingConversation() throws Exception {
        seedDocument();

        String first = mvc.perform(post("/api/chat/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(body("向量检索是什么？")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        long conversationId = objectMapper.readTree(first).get("conversationId").asLong();

        mvc.perform(post("/api/chat/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "那 HNSW 呢？",
                                "conversationId", conversationId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value(conversationId));

        assertThat(count("SELECT COUNT(*) FROM conversations")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM messages")).isEqualTo(4);
    }

    @Test
    void rejectsBlankQuestion() throws Exception {
        mvc.perform(post("/api/chat/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private void seedDocument() throws Exception {
        String content = """
                向量检索依赖嵌入模型把文本映射到高维空间，再用近似最近邻算法召回候选片段。
                HNSW 通过分层图结构在精度和延迟之间取一个平衡点，构建成本随数据量增长。
                评估检索质量通常看 Recall@k 与 MRR，但这两个指标不反映引用是否真的支持结论。
                """.repeat(4);

        String document = objectMapper.writeValueAsString(Map.of(
                "title", "向量检索笔记",
                "url", "https://example.com/posts/vector-search",
                "canonicalUrl", "https://example.com/posts/vector-search",
                "content", content,
                "contentHash", "chat-test-hash-1"));

        mvc.perform(post("/api/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(document))
                .andExpect(status().isCreated());
    }

    private String body(String question) throws Exception {
        return objectMapper.writeValueAsString(Map.of("question", question, "topK", 5));
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    static void cleanDatabase(JdbcClient jdbc) {
        jdbc.sql("DELETE FROM citations").update();
        jdbc.sql("DELETE FROM claims").update();
        jdbc.sql("DELETE FROM retrieval_records").update();
        jdbc.sql("DELETE FROM answers").update();
        jdbc.sql("DELETE FROM messages").update();
        jdbc.sql("DELETE FROM conversations").update();
        jdbc.sql("DELETE FROM chunks").update();
        jdbc.sql("DELETE FROM documents").update();
    }
}
