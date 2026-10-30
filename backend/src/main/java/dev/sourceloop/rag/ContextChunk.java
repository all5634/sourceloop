package dev.sourceloop.rag;

/** 一个资料片段，送给模型时带上来源信息。 */
public record ContextChunk(long chunkId, long documentId, String title, String url, String content) {
}
