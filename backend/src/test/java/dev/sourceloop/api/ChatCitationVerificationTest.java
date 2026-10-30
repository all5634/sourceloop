package dev.sourceloop.api;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.sourceloop.rag.ContextChunk;
import dev.sourceloop.rag.LlmClient;
import dev.sourceloop.rag.LlmRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 换上一个会「改写引文」的模型桩，验证核验确实能抓到不合格的引用。
 *
 * 这是整个项目最该有的一条测试：如果核验形同虚设，引用就只是装饰，
 * 项目的差异化价值也就没了。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:sqlite::memory:",
        "spring.datasource.hikari.maximum-pool-size=1"
})
@Import(ChatCitationVerificationTest.TamperingConfig.class)
class ChatCitationVerificationTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void reset() {
        ChatApiTest.cleanDatabase(jdbc);
    }

    @Test
    void marksRewrittenQuotesAsUnverified() throws Exception {
        seedDocument();

        mvc.perform(post("/api/chat/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(objectMapper.writeValueAsString(Map.of("question", "向量检索是什么？"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claims[0].citations[0].verified").value(false))
                .andExpect(jsonPath("$.claims[0].citations[0].note").value("not_found"))
                .andExpect(jsonPath("$.claims[0].supported").value(false));

        assertThat(jdbc.sql("SELECT COUNT(*) FROM citations WHERE verified = 0").query(Long.class).single())
                .isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM claims WHERE supported = 0").query(Long.class).single())
                .isEqualTo(1);
    }

    @TestConfiguration
    static class TamperingConfig {

        @Bean
        @Primary
        LlmClient tamperingLlmClient(ObjectMapper objectMapper) {
            return new LlmClient() {
                @Override
                public String name() {
                    return "tampering-test";
                }

                @Override
                public LlmCompletion complete(LlmRequest request) {
                    List<Map<String, Object>> claims = new ArrayList<>();

                    for (ContextChunk context : request.contexts().stream().limit(1).toList()) {
                        String original = context.content();
                        String quote = original.substring(0, Math.min(30, original.length())) + "（模型改写）";

                        Map<String, Object> citation = new LinkedHashMap<>();
                        citation.put("chunk_id", context.chunkId());
                        citation.put("quote", quote);

                        Map<String, Object> claim = new LinkedHashMap<>();
                        claim.put("text", "被改写的结论");
                        claim.put("citations", List.of(citation));
                        claims.add(claim);
                    }

                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("claims", claims);
                    payload.put("insufficient_evidence", claims.isEmpty());

                    try {
                        return new LlmCompletion(objectMapper.writeValueAsString(payload), 10, 20);
                    } catch (Exception error) {
                        throw new IllegalStateException(error);
                    }
                }
            };
        }
    }

    private void seedDocument() throws Exception {
        String content = """
                向量检索依赖嵌入模型把文本映射到高维空间，再用近似最近邻算法召回候选片段。
                HNSW 通过分层图结构在精度和延迟之间取一个平衡点，构建成本随数据量增长。
                """.repeat(4);

        mvc.perform(post("/api/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "向量检索笔记",
                                "canonicalUrl", "https://example.com/posts/vector-search",
                                "content", content,
                                "contentHash", "chat-verify-hash-1"))))
                .andExpect(status().isCreated());
    }
}
