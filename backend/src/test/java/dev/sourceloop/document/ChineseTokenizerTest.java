package dev.sourceloop.document;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChineseTokenizerTest {

    private final ChineseTokenizer tokenizer = new ChineseTokenizer();

    @Test
    void splitsChineseIntoWords() {
        List<String> tokens = tokenizer.tokens("向量检索的召回率");

        assertThat(tokens).contains("向量", "检索");
    }

    @Test
    void dropsPurePunctuation() {
        assertThat(tokenizer.tokens("，。！？；：（）")).isEmpty();
    }

    @Test
    void keepsLatinWordsAndNumbersLowercased() {
        List<String> tokens = tokenizer.tokens("HNSW 和 Recall@10 的对比");

        assertThat(tokens).contains("hnsw", "recall");
    }

    @Test
    void buildsAQuotedMatchExpression() {
        String expression = tokenizer.matchExpression("向量检索");

        assertThat(expression).contains("\"");
        assertThat(expression).containsIgnoringCase("OR");
    }

    @Test
    void emptyQueryProducesEmptyExpression() {
        assertThat(tokenizer.matchExpression("   ")).isEmpty();
        assertThat(tokenizer.matchExpression("，。")).isEmpty();
    }

    @Test
    void indexTextIsSpaceSeparated() {
        String indexed = tokenizer.indexText("向量检索");

        assertThat(indexed).doesNotContain("，");
        assertThat(indexed.split(" ")).hasSizeGreaterThan(1);
    }
}
