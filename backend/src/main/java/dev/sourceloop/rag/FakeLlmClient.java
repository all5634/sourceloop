package dev.sourceloop.rag;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
 * 引文必须是完整句子：切一半的引文看着像报错，而且会让人误以为系统把原文截断了。
 * 明显的标题行（"3.2 每一步分配了什么"这种）会被跳过 —— 它们不是证据。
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

    private static final int MAX_CLAIMS = 3;
    private static final int MIN_SENTENCE_LENGTH = 14;
    private static final int FALLBACK_LENGTH = 90;

    /** 三句话用不同连接词，读起来不像模板复读。 */
    private static final String[] CONNECTIVES = {"资料显示：", "资料还提到：", "此外，"};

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
        List<ContextChunk> contexts = request.contexts().stream().limit(MAX_CLAIMS).toList();
        Set<String> seen = new HashSet<>();

        for (ContextChunk context : contexts) {
            String quote = pickQuote(context.content());
            if (quote.isEmpty() || !seen.add(quote)) {
                continue;
            }

            Map<String, Object> citation = new LinkedHashMap<>();
            citation.put("chunk_id", context.chunkId());
            citation.put("quote", quote);

            Map<String, Object> claim = new LinkedHashMap<>();
            claim.put("text", CONNECTIVES[claims.size() % CONNECTIVES.length] + quote);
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

    /** 从片段里挑第一句「像证据」的完整句子。 */
    private static String pickQuote(String content) {
        if (content == null || content.isBlank()) {
            return "";
        }

        String text = content.strip();
        int cursor = 0;

        while (cursor < text.length()) {
            int end = nextSentenceEnd(text, cursor);
            if (end <= cursor) {
                end = cursor + 1;
            }

            String sentence = text.substring(cursor, end).strip();
            if (isMeaningful(sentence)) {
                return sentence;
            }
            cursor = end;
        }

        String fallback = text.length() <= FALLBACK_LENGTH ? text : text.substring(0, FALLBACK_LENGTH);
        return fallback.strip();
    }

    private static int nextSentenceEnd(String text, int start) {
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '。' || c == '！' || c == '？') {
                return i + 1;
            }
            if (c == '\n') {
                return i;
            }
        }
        return text.length();
    }

    private static boolean isMeaningful(String sentence) {
        if (sentence.length() < MIN_SENTENCE_LENGTH) {
            return false;
        }
        // 编号标题（3.2 xxx / 4.1.1 xxx）与 markdown 标题都不是证据
        if (sentence.matches("^\\d+([.．]\\d+)*[\\s、.].*")) {
            return false;
        }
        return !sentence.matches("^#+.*");
    }
}
