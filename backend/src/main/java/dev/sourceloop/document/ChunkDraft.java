package dev.sourceloop.document;

/**
 * 一个可检索的文本片段。
 *
 * 不变量：content 必须严格等于所在文档 content 的 [startOffset, endOffset) 子串。
 * 这条不变量是「点引用跳转到原文位置」的前提，由 TextChunker 保证、由测试守护。
 */
public record ChunkDraft(int index, int startOffset, int endOffset, String content) {
}
