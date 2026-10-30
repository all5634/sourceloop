package dev.sourceloop.document;

public class DocumentNotFoundException extends RuntimeException {

    private final long id;

    public DocumentNotFoundException(long id) {
        super("资料不存在：" + id);
        this.id = id;
    }

    public long getId() {
        return id;
    }
}
