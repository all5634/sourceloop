package dev.sourceloop.rag;

import java.util.List;

import dev.sourceloop.retrieval.RetrievalHit;

/** 一次问答的完整结果。同步接口直接返回它，SSE 接口把它拆成事件发出去。 */
public record ChatResult(
        long conversationId,
        long userMessageId,
        long answerId,
        boolean refused,
        String answer,
        String model,
        String promptVersion,
        String retriever,
        int topK,
        long latencyMs,
        Integer tokensIn,
        Integer tokensOut,
        List<Claim> claims,
        List<RetrievalHit> retrieved) {

    public record Claim(int index, String text, boolean supported, List<Citation> citations) {
    }

    /**
     * content / startOffset / endOffset 一起返回，前端才能把引文定位回原文；
     * 没有这三个字段，引用就只是一个好看的编号。
     */
    public record Citation(
            long chunkId,
            long documentId,
            String title,
            String url,
            String quote,
            boolean verified,
            String note,
            String content,
            int startOffset,
            int endOffset) {
    }
}
