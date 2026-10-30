package dev.sourceloop.document;

/** 内容已存在。这不是错误，是正常结果 —— 由调用方决定提示还是忽略。 */
public class DuplicateDocumentException extends RuntimeException {

    private final long existingId;

    public DuplicateDocumentException(long existingId, String title) {
        super("内容已存在：" + title);
        this.existingId = existingId;
    }

    public long getExistingId() {
        return existingId;
    }
}
