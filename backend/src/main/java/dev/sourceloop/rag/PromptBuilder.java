package dev.sourceloop.rag;

import java.util.List;

/**
 * 提示词构造。版本号写进 answers.prompt_version —— 换了提示词而不记录版本，
 * 后续实验的结果就没法解释。
 */
@org.springframework.stereotype.Component
public class PromptBuilder {

    public static final String PROMPT_VERSION = "v1";

    private static final String SYSTEM = """
            你是 SourceLoop 的研究助理，只能依据用户提供的资料片段回答。

            输出要求（必须严格遵守）：
            1. 只输出一个 JSON 对象，不要 markdown 代码块，不要任何解释性文字；
            2. 结构：{"claims":[{"text":"结论","citations":[{"chunk_id":1,"quote":"原文片段"}]}],"insufficient_evidence":false}
            3. 每个 claim 至少带一条 citation；quote 必须是对应 chunk 原文的连续子串，
               逐字复制，不许改写、不许拼接不同位置的内容；
            4. 资料不足以回答时，claims 为空数组，insufficient_evidence 设为 true；
            5. 不要使用资料之外的知识，不要编造 chunk_id。
            """;

    public Prompt build(String question, List<ContextChunk> contexts) {
        StringBuilder user = new StringBuilder();
        user.append("问题：").append(question.strip()).append("\n\n资料片段：\n");

        for (ContextChunk context : contexts) {
            user.append("\n[chunk ").append(context.chunkId()).append("] ");
            if (context.title() != null && !context.title().isBlank()) {
                user.append("标题：").append(context.title()).append(" ");
            }
            if (context.url() != null && !context.url().isBlank()) {
                user.append("来源：").append(context.url());
            }
            user.append("\n原文：").append(context.content()).append("\n");
        }

        return new Prompt(SYSTEM, user.toString(), PROMPT_VERSION, contexts);
    }

    public record Prompt(String system, String user, String version, List<ContextChunk> contexts) {
    }
}
