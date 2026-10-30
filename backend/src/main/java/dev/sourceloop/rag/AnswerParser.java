package dev.sourceloop.rag;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/** 解析模型输出。模型偶尔会套 markdown 代码块，这里剥掉再解析。 */
@Component
public class AnswerParser {

    private final ObjectMapper objectMapper;

    public AnswerParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public ParsedAnswer parse(String rawOutput) {
        String cleaned = stripCodeFence(rawOutput);
        try {
            ParsedAnswer answer = objectMapper.readValue(cleaned, ParsedAnswer.class);
            if (answer == null) {
                return new ParsedAnswer(List.of(), true);
            }
            return answer;
        } catch (Exception error) {
            throw new InvalidModelOutputException("模型输出不是合法 JSON：" + error.getMessage(), rawOutput);
        }
    }

    private static String stripCodeFence(String raw) {
        String text = raw == null ? "" : raw.strip();
        if (!text.startsWith("```")) {
            return text;
        }
        int firstNewline = text.indexOf('\n');
        if (firstNewline < 0) {
            return text;
        }
        String body = text.substring(firstNewline + 1);
        int closing = body.lastIndexOf("```");
        return (closing >= 0 ? body.substring(0, closing) : body).strip();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ParsedAnswer(
            List<ParsedClaim> claims,
            @JsonProperty("insufficient_evidence") boolean insufficientEvidence) {

        public ParsedAnswer {
            claims = claims == null ? List.of() : claims;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ParsedClaim(String text, List<ParsedCitation> citations) {

        public ParsedClaim {
            citations = citations == null ? List.of() : citations;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ParsedCitation(
            @JsonProperty("chunk_id") Long chunkId,
            String quote) {
    }

    public static class InvalidModelOutputException extends RuntimeException {

        private final String rawOutput;

        public InvalidModelOutputException(String message, String rawOutput) {
            super(message);
            this.rawOutput = rawOutput;
        }

        public String getRawOutput() {
            return rawOutput;
        }
    }
}
