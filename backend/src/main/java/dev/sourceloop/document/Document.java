package dev.sourceloop.document;

public record Document(
        long id,
        String title,
        String url,
        String canonicalUrl,
        String sourceType,
        String content,
        String contentHash,
        String lang,
        int charCount,
        String status,
        String fetchedAt,
        String createdAt) {
}
