package dev.sourceloop.document;

/** 列表用的轻量投影：不返回正文，避免列表接口把几百 KB 文本一起吐出来。 */
public record DocumentSummary(
        long id,
        String title,
        String url,
        String createdAt,
        int charCount,
        int chunkCount) {
}
