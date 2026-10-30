package dev.sourceloop.retrieval;

/**
 * 一条检索结果。offset 是该片段在原文中的位置，前端据此高亮引用。
 *
 * score 的语义由 scoreKind 决定（BM25 是负数、无上界），不同检索器的分数
 * 不可直接比较 —— 跨方法比较只能靠指标，不靠分数。
 */
public record RetrievalHit(
        long chunkId,
        long documentId,
        String title,
        String url,
        String content,
        int startOffset,
        int endOffset,
        int rank,
        Double score,
        String scoreKind) {
}
