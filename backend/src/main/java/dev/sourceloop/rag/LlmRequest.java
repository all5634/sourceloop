package dev.sourceloop.rag;

import java.util.List;

/**
 * 送给模型的一次请求。
 *
 * 上下文单独传一份结构化的，而不是只拼进 prompt 字符串：假模型和评估代码
 * 需要按 chunk 组织输出，从字符串里反解析 chunk_id 是自找麻烦。
 */
public record LlmRequest(String systemPrompt, String userPrompt, List<ContextChunk> contexts) {
}
