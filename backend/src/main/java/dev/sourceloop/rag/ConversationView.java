package dev.sourceloop.rag;

import java.util.List;

/** 回看历史会话用的视图。claims 与引用都从库里读，不重新调用模型。 */
public record ConversationView(long id, String title, String createdAt, List<Message> messages) {

    public record Summary(long id, String title, String createdAt, int messageCount) {
    }

    public record Message(
            long id,
            String role,
            String content,
            String createdAt,
            boolean refused,
            List<ChatResult.Claim> claims) {
    }
}
