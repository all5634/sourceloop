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
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 端到端验证 M2 的验收标准：
 * 写入 → 切分 → 分词 → FTS5 检索 → 去重 → 删除。
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:sqlite::memory:",
        "spring.datasource.hikari.maximum-pool-size=1"
})
class DocumentApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void cleanDatabase() {
        // 先删片段，让触发器把 FTS 行一起清掉
        jdbc.sql("DELETE FROM chunks").update();
        jdbc.sql("DELETE FROM documents").update();
    }

    @Test
    void createsDocumentAndIndexesChunks() throws Exception {
        long id = createSample("向量检索笔记", longContent(), "hash-1");

        mvc.perform(get("/api/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(id))
                .andExpect(jsonPath("$.items[0].title").value("向量检索笔记"))
                .andExpect(jsonPath("$.items[0].chunkCount").value(org.hamcrest.Matchers.greaterThan(1)));
    }

    @Test
    void duplicateContentReturns409WithExistingId() throws Exception {
        long id = createSample("向量检索笔记", longContent(), "hash-1");

        // 不同 URL、不同标题，但 contentHash 相同 —— 转载/镜像应当被判为同一篇
        String body = objectMapper.writeValueAsString(Map.of(
                "title", "同一篇文章的转载",
                "url", "https://mirror.example.com/post",
                "content", longContent(),
                "contentHash", "hash-1"));

        mvc.perform(post("/api/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_DOCUMENT"))
                .andExpect(jsonPath("$.existingId").value(id));
    }

    @Test
    void searchFindsChineseChunksByKeyword() throws Exception {
        createSample("向量检索笔记", longContent(), "hash-1");

        MvcResult result = mvc.perform(get("/api/search").param("q", "向量检索").param("k", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retriever").value("fts"))
                .andExpect(jsonPath("$.hits").isNotEmpty())
                .andReturn();

        String json = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json).contains("向量");
        assertThat(objectMapper.readTree(json).get("hits").get(0).get("content").asText())
                .contains("向量检索");
    }

    @Test
    void searchReturnsNothingForUnrelatedQuery() throws Exception {
        createSample("向量检索笔记", longContent(), "hash-1");

        mvc.perform(get("/api/search").param("q", "烘焙面包"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hits").isEmpty());
    }

    @Test
    void deleteRemovesDocumentAndItsSearchHits() throws Exception {
        long id = createSample("向量检索笔记", longContent(), "hash-1");

        mvc.perform(delete("/api/documents/{id}", id))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/documents/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DOCUMENT_NOT_FOUND"));

        mvc.perform(get("/api/search").param("q", "向量检索"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hits").isEmpty());
    }

    @Test
    void rejectsBlankTitle() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "title", "  ",
                "content", longContent(),
                "contentHash", "hash-x"));

        mvc.perform(post("/api/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void healthReportsDocumentCount() throws Exception {
        createSample("向量检索笔记", longContent(), "hash-1");

        mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.documents").value(1));
    }

    private long createSample(String title, String content, String hash) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "title", title,
                "url", "https://example.com/posts/vector-search",
                "canonicalUrl", "https://example.com/posts/vector-search",
                "content", content,
                "contentHash", hash,
                "sourceType", "web",
                "lang", "zh-CN"));

        String response = mvc.perform(post("/api/documents")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        return objectMapper.readTree(response).get("id").asLong();
    }

    private static String longContent() {
        String paragraph = "向量检索依赖嵌入模型把文本映射到高维空间，再用近似最近邻算法召回候选片段。"
                + "HNSW 通过分层图结构在精度和延迟之间取一个平衡点，构建成本随数据量增长。"
                + "评估检索质量通常看 Recall@k 与 MRR，但这两个指标不反映引用是否真的支持结论。";
        return (paragraph + "\n\n").repeat(6).strip();
    }
}
