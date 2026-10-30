package dev.sourceloop.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnswerParserTest {

    private final AnswerParser parser = new AnswerParser(new ObjectMapper());

    @Test
    void parsesPlainJson() {
        AnswerParser.ParsedAnswer answer = parser.parse("""
                {"claims":[{"text":"结论","citations":[{"chunk_id":7,"quote":"原文"}]}],
                 "insufficient_evidence":false}
                """);

        assertThat(answer.claims()).hasSize(1);
        assertThat(answer.claims().getFirst().citations()).hasSize(1);
        assertThat(answer.claims().getFirst().citations().getFirst().chunkId()).isEqualTo(7L);
        assertThat(answer.insufficientEvidence()).isFalse();
    }

    @Test
    void stripsMarkdownCodeFence() {
        AnswerParser.ParsedAnswer answer = parser.parse("""
                ```json
                {"claims":[],"insufficient_evidence":true}
                ```
                """);

        assertThat(answer.claims()).isEmpty();
        assertThat(answer.insufficientEvidence()).isTrue();
    }

    @Test
    void missingClaimsMeansNoClaims() {
        AnswerParser.ParsedAnswer answer = parser.parse("{\"insufficient_evidence\":true}");

        assertThat(answer.claims()).isEmpty();
        assertThat(answer.insufficientEvidence()).isTrue();
    }

    @Test
    void rejectsMalformedJson() {
        assertThatThrownBy(() -> parser.parse("这不是 JSON"))
                .isInstanceOf(AnswerParser.InvalidModelOutputException.class);
    }
}
