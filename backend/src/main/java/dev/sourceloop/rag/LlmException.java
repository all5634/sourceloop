package dev.sourceloop.rag;

/** 模型调用失败（网络、鉴权、限流、空响应）。与「模型输出不合法」区分开。 */
public class LlmException extends RuntimeException {

    public LlmException(String message) {
        super(message);
    }

    public LlmException(String message, Throwable cause) {
        super(message, cause);
    }
}
