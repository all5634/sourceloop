package dev.sourceloop.rag;

public class ConversationNotFoundException extends RuntimeException {

    private final long id;

    public ConversationNotFoundException(long id) {
        super("会话不存在：" + id);
        this.id = id;
    }

    public long getId() {
        return id;
    }
}
