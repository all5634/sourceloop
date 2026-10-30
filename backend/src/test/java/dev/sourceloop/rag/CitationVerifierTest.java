package dev.sourceloop.rag;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CitationVerifierTest {

    private final CitationVerifier verifier = new CitationVerifier();

    private static final String CHUNK = """
            向量检索依赖嵌入模型把文本映射到高维空间，再用近似最近邻算法召回候选片段。
            HNSW 通过分层图结构在精度和延迟之间取一个平衡点。
            """;

    @Test
    void acceptsAnExactQuote() {
        CitationVerifier.Verification result =
                verifier.verify("向量检索依赖嵌入模型把文本映射到高维空间", CHUNK);

        assertThat(result.verified()).isTrue();
        assertThat(result.note()).isNull();
    }

    @Test
    void toleratesWhitespaceDifferences() {
        // 原文在句号后是换行，模型给的是空格：归一化后都是单个空格，应当匹配
        CitationVerifier.Verification result =
                verifier.verify("召回候选片段。\nHNSW 通过分层图结构", CHUNK);

        assertThat(result.verified()).isTrue();
    }

    @Test
    void toleratesFullWidthPunctuation() {
        // 原文是中文逗号，模型写成 ASCII 逗号：NFKC 会把全角形式映射成半角
        CitationVerifier.Verification result =
                verifier.verify("把文本映射到高维空间,再用近似最近邻算法", CHUNK);

        assertThat(result.verified()).isTrue();
    }

    @Test
    void doesNotUnifyIdeographicFullStopWithAsciiDot() {
        // 已知限制：NFKC 不会把 "。" 映射成 "."。模型若把句号改成 ASCII，
        // 这里判为未通过 —— 引用核验宁可漏判，不可错判。
        CitationVerifier.Verification result = verifier.verify("召回候选片段.", CHUNK);

        assertThat(result.verified()).isFalse();
        assertThat(result.note()).isEqualTo("not_found");
    }

    @Test
    void rejectsARewrittenQuote() {
        CitationVerifier.Verification result =
                verifier.verify("向量检索通过嵌入模型把文本压缩到低维空间", CHUNK);

        assertThat(result.verified()).isFalse();
        assertThat(result.note()).isEqualTo("not_found");
    }

    @Test
    void rejectsAnEmptyQuote() {
        assertThat(verifier.verify("   ", CHUNK).note()).isEqualTo("empty_quote");
        assertThat(verifier.verify(null, CHUNK).note()).isEqualTo("empty_quote");
    }

    @Test
    void rejectsAQuoteLongerThanTheChunk() {
        String quote = CHUNK.repeat(3);

        assertThat(verifier.verify(quote, CHUNK).verified()).isFalse();
    }
}
