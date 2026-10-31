package dev.sourceloop.rag;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 用本地假服务器验证请求体与响应解析，不花真实 token。
 * 这里只测协议对接，不测模型质量 —— 后者是评估脚本的事。
 */
class OpenAiCompatibleClientTest {

    private static final String RESPONSE = """
            {"choices":[{"message":{"role":"assistant","content":"{\\"claims\\":[]}"}}],
             "usage":{"prompt_tokens":11,"completion_tokens":7}}
            """;

    @Test
    void sendsAPlainChatCompletionRequest() throws IOException {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();

        HttpServer server = server(exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, RESPONSE);
        });

        try {
            OpenAiCompatibleClient client = new OpenAiCompatibleClient(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                    "test-key", "deepseek-chat", 0.2, 1000);

            LlmClient.LlmCompletion completion = client.complete(
                    new LlmRequest("系统提示", "用户问题", List.of()));

            assertThat(completion.text()).contains("claims");
            assertThat(completion.tokensIn()).isEqualTo(11);
            assertThat(completion.tokensOut()).isEqualTo(7);

            assertThat(auth.get()).isEqualTo("Bearer test-key");
            assertThat(body.get())
                    .contains("\"model\":\"deepseek-chat\"")
                    .contains("系统提示")
                    .contains("用户问题")
                    .contains("\"response_format\":{\"type\":\"json_object\"}");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void explainsUnauthorizedResponses() throws IOException {
        HttpServer server = server(exchange -> {
            byte[] error = "{\"error\":\"invalid key\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(401, error.length);
            exchange.getResponseBody().write(error);
            exchange.close();
        });

        try {
            OpenAiCompatibleClient client = new OpenAiCompatibleClient(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
                    "bad-key", "deepseek-chat", 0.2, 1000);

            assertThatThrownBy(() -> client.complete(new LlmRequest("s", "u", List.of())))
                    .isInstanceOf(LlmException.class)
                    .hasMessageContaining("鉴权失败");
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer server(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", handler);
        server.start();
        return server;
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
