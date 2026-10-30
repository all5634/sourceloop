package dev.sourceloop.api;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import dev.sourceloop.api.dto.ChatRequest;
import dev.sourceloop.rag.ChatResult;
import dev.sourceloop.rag.ChatService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 问答接口，两种形态共用同一个 ChatService：
 * - POST /api/chat        SSE，给界面用
 * - POST /api/chat/sync   同步 JSON，给测试与 M5 的评估脚本用
 *
 * 事件顺序：meta → token* → citations → done（出错时是 error）。
 */
@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final long SSE_TIMEOUT_MS = 120_000L;
    private static final int TOKEN_SLICE = 12;

    private final ChatService chatService;
    private final ExecutorService chatExecutor;

    public ChatController(ChatService chatService, ExecutorService chatExecutor) {
        this.chatService = chatService;
        this.chatExecutor = chatExecutor;
    }

    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@Valid @RequestBody ChatRequest request) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        chatExecutor.execute(() -> stream(emitter, request));
        return emitter;
    }

    @PostMapping("/sync")
    public ChatResult chatSync(@Valid @RequestBody ChatRequest request) {
        return chatService.answer(request.question(), request.conversationId(), request.topK());
    }

    private void stream(SseEmitter emitter, ChatRequest request) {
        try {
            ChatResult result = chatService.answer(request.question(), request.conversationId(), request.topK());

            emitter.send(SseEmitter.event().name("meta").data(payload(
                    "conversationId", result.conversationId(),
                    "userMessageId", result.userMessageId(),
                    "answerId", result.answerId(),
                    "model", result.model(),
                    "promptVersion", result.promptVersion(),
                    "retriever", result.retriever(),
                    "topK", result.topK(),
                    "hitCount", result.retrieved().size())));

            for (String slice : slices(result.answer())) {
                emitter.send(SseEmitter.event().name("token").data(payload("text", slice)));
            }

            emitter.send(SseEmitter.event().name("citations").data(result.claims()));

            emitter.send(SseEmitter.event().name("done").data(payload(
                    "answerId", result.answerId(),
                    "refused", result.refused(),
                    "latencyMs", result.latencyMs(),
                    "tokensIn", result.tokensIn(),
                    "tokensOut", result.tokensOut())));

            emitter.complete();
        } catch (Exception error) {
            log.warn("问答流式输出失败", error);
            try {
                emitter.send(SseEmitter.event().name("error").data(payload(
                        "code", "CHAT_FAILED",
                        "message", error.getMessage() == null ? "问答失败" : error.getMessage())));
            } catch (IOException ignored) {
                // 客户端已经断开，没什么可做的
            }
            emitter.completeWithError(error);
        }
    }

    private static java.util.List<String> slices(String text) {
        java.util.List<String> pieces = new java.util.ArrayList<>();
        if (text == null || text.isEmpty()) {
            return pieces;
        }
        for (int start = 0; start < text.length(); start += TOKEN_SLICE) {
            pieces.add(text.substring(start, Math.min(start + TOKEN_SLICE, text.length())));
        }
        return pieces;
    }

    private static Map<String, Object> payload(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }
}
