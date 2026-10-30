package dev.sourceloop.rag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 确定性的「假模型」。
 *
 * 不调用任何外部服务，按固定规则从上下文里摘出原文片段作为引用。它的价值在于：
 * 整条 RAG 链路（检索 → 提示词 → 解析 → 引用核验 → 落库）可以写测试、可以复现，
 * 不会因为模型今天心情不同而变。接真实模型时替换的是这个类，链路本身不动。
 *
 * 注意：它摘的引文一定是原文子串，所以核验一定通过。要测「核验失败」的路径，
 * 在测试里换一个会篡改引文的桩，别在这里加开关。
 *
 * 开关：sourceloop.llm.provider 缺省为 fake；接入真实模型时新增一个
 * LlmClient 实现并把它标成 openai-compatible，这个 bean 就不会再创建。
 */
@Component
@ConditionalOnProperty(name = "sourceloop.llm.provider", havingValue = "fake", matchIfMissing = true)
public class FakeLlmClient implements LlmClient {

    public static final String MODEL_NAME = "fake-deterministic-v1";

    /** 每条引文取这么长，够看出是哪句话，又不至于整段贴进去。 */
    private static final int QUOTE_LENGTH = 48;
    private static final int MAX_CLAIMS = 3;

    private final ObjectMapper objectMapper;

    public FakeLlmClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return MODEL_NAME;
    }

    @Override
    public LlmCompletion complete(LlmRequest request) {
        List<Map<String, Object>> claims = new ArrayList<>();

        for (ContextChunk context : request.contexts().stream().limit(MAX_CLAIMS).toList()) {
            String quote = firstSentence(context.content());
            if (quote.isEmpty()) {
                continue;
            }

            Map<String, Object> citation = new LinkedHashMap<>();
            citation.put("chunk_id", context.chunkId());
            citation.put("quote", quote);

            Map<String, Object> claim = new LinkedHashMap<>();
            claim.put("text", "资料提到：" + shorten(quote, 28));
            claim.put("citations", List.of(citation));
            claims.add(claim);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("claims", claims);
        payload.put("insufficient_evidence", claims.isEmpty());

        try {
            return new LlmCompletion(objectMapper.writeValueAsString(payload), 0, 0);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法序列化假模型的输出", error);
        }
    }

    private static String firstSentence(String content) {
        String trimmed = content.strip();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '\n') {
                return trimmed.substring(0, i + 1).strip();
            }
        }
        return shorten(trimmed, QUOTE_LENGTH);
    }

    private static String shorten(String text, int limit) {
        return text.length() <= limit ? text : text.substring(0, limit);
    }
}
