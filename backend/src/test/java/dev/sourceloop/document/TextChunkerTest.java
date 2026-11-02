package dev.sourceloop.document;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextChunkerTest {

    private final TextChunker chunker =
            new TextChunker(TextChunker.DEFAULT_TARGET, TextChunker.DEFAULT_MAX);

    @Test
    void everyChunkIsAnExactSubstringOfTheSource() {
        String content = longContent();

        List<ChunkDraft> chunks = chunker.split(content);

        assertThat(chunks).hasSizeGreaterThan(1);
        for (ChunkDraft chunk : chunks) {
            assertThat(content.substring(chunk.startOffset(), chunk.endOffset()))
                    .as("第 %d 块必须是原文的精确子串", chunk.index())
                    .isEqualTo(chunk.content());
        }
    }

    @Test
    void chunksAreOrderedAndDoNotOverlap() {
        String content = longContent();
        List<ChunkDraft> chunks = chunker.split(content);

        for (int i = 1; i < chunks.size(); i++) {
            assertThat(chunks.get(i).startOffset())
                    .isGreaterThanOrEqualTo(chunks.get(i - 1).endOffset());
        }
        for (int i = 0; i < chunks.size(); i++) {
            assertThat(chunks.get(i).index()).isEqualTo(i);
        }
    }

    @Test
    void chunksCoverTheWholeDocument() {
        String content = longContent();

        String joined = chunker.split(content).stream()
                .map(ChunkDraft::content)
                .collect(Collectors.joining(""));

        // 块之间丢掉的只是空白（段落分隔符），正文必须一字不差
        assertThat(joined.replaceAll("\\s", ""))
                .isEqualTo(content.replaceAll("\\s", ""));
    }

    @Test
    void noChunkExceedsTheHardLimit() {
        // 单段、无空行、无句末标点：只能硬切
        String content = "分布式系统".repeat(400);

        List<ChunkDraft> chunks = chunker.split(content);

        assertThat(chunks).isNotEmpty();
        assertThat(chunks).allSatisfy(chunk ->
                assertThat(chunk.content().length()).isLessThanOrEqualTo(TextChunker.DEFAULT_MAX));
    }

    @Test
    void singleShortParagraphIsOneChunk() {
        String content = "只有一句话。";

        List<ChunkDraft> chunks = chunker.split(content);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.getFirst().content()).isEqualTo(content);
        assertThat(chunks.getFirst().startOffset()).isZero();
        assertThat(chunks.getFirst().endOffset()).isEqualTo(content.length());
    }

    @Test
    void blankInputProducesNothing() {
        assertThat(chunker.split(null)).isEmpty();
        assertThat(chunker.split("")).isEmpty();
        assertThat(chunker.split("  \n\n \t ")).isEmpty();
    }

    private static String longContent() {
        String paragraph = "向量检索依赖嵌入模型把文本映射到高维空间，再用近似最近邻算法召回候选片段。"
                + "HNSW 通过分层图结构在精度和延迟之间取一个平衡点，构建成本随数据量增长。"
                + "评估检索质量通常看 Recall@k 与 MRR，但这两个指标不反映引用是否真的支持结论。";
        return (paragraph + "\n\n").repeat(6).strip();
    }
}
