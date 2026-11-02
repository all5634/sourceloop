package dev.sourceloop.rag;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 查询改写：把用户的口语问题改写成更适合关键词检索的形式。
 *
 * 实测口语版的 Recall@1 比术语版低 16 个点，原因就是 BM25 只认字面。
 * 改写要做的是把「旋钮」换成「参数」、把「两路」换成「混合检索」这类替换。
 *
 * 两条防御性设计：
 * 1. 让模型输出 JSON（客户端强制 json_object），解析失败就退回原查询 —— 改写失败不能比不改写更糟；
 * 2. 结果长度设上限，避免模型输出一整段解释把检索带偏。
 */
@Component
public class QueryRewriter {

    private static final Logger log = LoggerFactory.getLogger(QueryRewriter.class);
    public static final String PROMPT_VERSION = "rewrite-v1";
    private static final int MAX_LENGTH = 120;

    private static final String SYSTEM = """
            你是检索查询改写器。把用户的问题改写成更容易被技术文档关键词命中的查询。

            要求：
            1. 保留原意，补全指代（把「它」换成具体名词）；
            2. 用技术文档里常见的术语替换口语表达；
            3. 只输出 JSON：{"query":"改写后的查询"}，不要解释、不要多余字段；
            4. 改写后的查询不超过 60 个字。
            """;

    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;

    public QueryRewriter(LlmClient llmClient, ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    public String rewrite(String question) {
        try {
            LlmClient.LlmCompletion completion = llmClient.complete(
                    new LlmRequest(SYSTEM, question, java.util.List.of()));
            return sanitize(completion.text(), question);
        } catch (RuntimeException error) {
            log.warn("查询改写失败，退回原查询：{}", error.getMessage());
            return question;
        }
    }

    private String sanitize(String raw, String fallback) {
        try {
            JsonNode node = objectMapper.readTree(raw);
            String query = node.path("query").asText("").strip();
            if (query.isEmpty()) {
                return fallback;
            }
            return query.length() > MAX_LENGTH ? query.substring(0, MAX_LENGTH) : query;
        } catch (Exception error) {
            return fallback;
        }
    }
}
