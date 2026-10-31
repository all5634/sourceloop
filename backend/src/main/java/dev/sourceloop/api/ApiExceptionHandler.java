package dev.sourceloop.api;

import java.util.LinkedHashMap;
import java.util.Map;

import dev.sourceloop.document.DocumentNotFoundException;
import dev.sourceloop.document.DuplicateDocumentException;
import dev.sourceloop.rag.ConversationNotFoundException;
import dev.sourceloop.rag.LlmException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 统一错误形状：{ code, message, details? }。
 * 扩展侧按 code 分支（DUPLICATE_DOCUMENT 是正常结果，不是错误），
 * 所以 code 必须稳定，不能是把异常类名拼出来的东西。
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(DuplicateDocumentException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, Object> handleDuplicate(DuplicateDocumentException error) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "DUPLICATE_DOCUMENT");
        body.put("message", "内容已存在");
        body.put("existingId", error.getExistingId());
        return body;
    }

    @ExceptionHandler(DocumentNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, Object> handleNotFound(DocumentNotFoundException error) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "DOCUMENT_NOT_FOUND");
        body.put("message", error.getMessage());
        body.put("documentId", error.getId());
        return body;
    }

    @ExceptionHandler(ConversationNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, Object> handleConversationNotFound(ConversationNotFoundException error) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "CONVERSATION_NOT_FOUND");
        body.put("message", error.getMessage());
        body.put("conversationId", error.getId());
        return body;
    }

    /** 模型侧的问题（鉴权、限流、断网）不是本服务的 500，用 502 区分开。 */
    @ExceptionHandler(LlmException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public Map<String, Object> handleLlm(LlmException error) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "MODEL_UNAVAILABLE");
        body.put("message", error.getMessage());
        return body;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleValidation(MethodArgumentNotValidException error) {
        Map<String, String> fields = new LinkedHashMap<>();
        error.getBindingResult().getFieldErrors()
                .forEach(fieldError -> fields.put(fieldError.getField(), fieldError.getDefaultMessage()));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "VALIDATION_ERROR");
        body.put("message", "请求参数不合法");
        body.put("details", fields);
        return body;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, Object> handleIllegalArgument(IllegalArgumentException error) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "BAD_REQUEST");
        body.put("message", error.getMessage());
        return body;
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Map<String, Object> handleUnexpected(Exception error) {
        log.error("未处理的异常", error);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "INTERNAL_ERROR");
        body.put("message", "服务内部错误");
        return body;
    }
}
