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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 会话回看：列表、详情、引用还原。 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:sqlite::memory:",
        "spring.datasource.hikari.maximum-pool-size=1"
})
class ConversationApiTest {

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
    void listsConversationsNewestFirst() throws Exception {
        seedDocument();

        long first = ask("向量检索是什么？");
        long second = ask("HNSW 的构建成本如何？");

        mvc.perform(get("/api/conversations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(second))
                .andExpect(jsonPath("$[0].messageCount").value(2))
                .andExpect(jsonPath("$[1].id").value(first));
    }

    @Test
    void restoresMessagesAndCitations() throws Exception {
        seedDocument();
        long conversationId = ask("向量检索是什么？");

        mvc.perform(get("/api/conversations/{id}", conversationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.messages[0].content").value("向量检索是什么？"))
                .andExpect(jsonPath("$.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.messages[1].refused").value(false))
                .andExpect(jsonPath("$.messages[1].claims[0].citations[0].verified").value(true))
                .andExpect(jsonPath("$.messages[1].claims[0].citations[0].content").isNotEmpty())
                .andExpect(jsonPath("$.messages[1].claims[0].citations[0].startOffset").isNumber());
    }

    @Test
    void returns404ForUnknownConversation() throws Exception {
        mvc.perform(get("/api/conversations/{id}", 9999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSATION_NOT_FOUND"));
    }

    private long ask(String question) throws Exception {
        String response = mvc.perform(post("/api/chat/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content(objectMapper.writeValueAsString(Map.of("question", question))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        return objectMapper.readTree(response).get("conversationId").asLong();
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
                                "canonicalUrl", "https://example.com/posts/conversation-test",
                                "content", content,
                                "contentHash", "conversation-test-hash-1"))))
                .andExpect(status().isCreated());
    }
}
