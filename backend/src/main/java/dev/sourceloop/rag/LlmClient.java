package dev.sourceloop.rag;

/**
 * 模型客户端。
 *
 * 现在只有一个确定性实现（FakeLlmClient）。接入真实模型时新增一个
 * OpenAI 兼容实现即可 —— DeepSeek、Kimi、通义、OpenAI 都是同一套协议，
 * 换的只是 base-url 和 model。
 */
public interface LlmClient {

    String name();

    LlmCompletion complete(LlmRequest request);

    /** 模型返回的原始文本与用量。 */
    record LlmCompletion(String text, Integer tokensIn, Integer tokensOut) {
    }
}
