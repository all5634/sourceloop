package dev.sourceloop.rag;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * OpenAI 兼容协议的模型客户端。
 *
 * DeepSeek、Kimi、通义、OpenAI 都是同一套 /chat/completions 协议，换的只是
 * base-url 与 model。这里刻意不绑任何一家厂商的 SDK。
 *
 * 开启方式：backend/.env 里设置 sourceloop.llm.provider=openai-compatible。
 * 未配置时这个 bean 不会创建，仍走 FakeLlmClient。
 */
@Component
@ConditionalOnProperty(name = "sourceloop.llm.provider", havingValue = "openai-compatible")
public class OpenAiCompatibleClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleClient.class);

    private final RestClient client;
    private final String chatUrl;
    private final String model;
    private final double temperature;
    private final int maxTokens;

    public OpenAiCompatibleClient(
            @Value("${sourceloop.llm.base-url}") String baseUrl,
            @Value("${sourceloop.llm.api-key}") String apiKey,
            @Value("${sourceloop.llm.model}") String model,
            @Value("${sourceloop.llm.temperature:0.2}") double temperature,
            @Value("${sourceloop.llm.max-tokens:2000}") int maxTokens) {

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "缺少 sourceloop.llm.api-key。把 key 写进 backend/.env，例如：" +
                            "sourceloop.llm.api-key=sk-...");
        }

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(90));

        // 用绝对地址而不是 baseUrl + "/path"：RestClient 会丢掉 baseUrl 里的 /v1
        this.chatUrl = baseUrl.replaceAll("/+$", "") + "/chat/completions";
        this.model = model;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.client = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .build();
    }

    @Override
    public String name() {
        return model;
    }

    @Override
    public LlmCompletion complete(LlmRequest request) {
        ChatRequest payload = new ChatRequest(
                model,
                List.of(
                        new ChatMessage("system", request.systemPrompt()),
                        new ChatMessage("user", request.userPrompt())),
                temperature,
                maxTokens,
                Map.of("type", "json_object"));

        ChatResponse response;
        try {
            response = client.post()
                    .uri(chatUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(ChatResponse.class);
        } catch (RestClientResponseException error) {
            int status = error.getStatusCode().value();
            String detail = status == 401 ? "鉴权失败，检查 api-key" : "接口返回 " + status;
            throw new LlmException(detail, error);
        } catch (ResourceAccessException error) {
            throw new LlmException("连不上模型接口：" + error.getMessage(), error);
        }

        if (response == null || response.choices() == null || response.choices().isEmpty()) {
            throw new LlmException("模型没有返回任何选项");
        }

        String content = response.choices().getFirst().message() == null
                ? null
                : response.choices().getFirst().message().content();

        if (content == null || content.isBlank()) {
            throw new LlmException("模型返回了空内容");
        }

        Integer tokensIn = response.usage() == null ? null : response.usage().promptTokens();
        Integer tokensOut = response.usage() == null ? null : response.usage().completionTokens();
        log.debug("model={} in={} out={}", model, tokensIn, tokensOut);

        return new LlmCompletion(content, tokensIn, tokensOut);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatRequest(
            String model,
            List<ChatMessage> messages,
            double temperature,
            @JsonProperty("max_tokens") int maxTokens,
            @JsonProperty("response_format") Map<String, String> responseFormat) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatMessage(String role, String content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChatResponse(List<Choice> choices, Usage usage) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Choice(ChatMessage message) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Usage(
            @JsonProperty("prompt_tokens") Integer promptTokens,
            @JsonProperty("completion_tokens") Integer completionTokens) {
    }
}
