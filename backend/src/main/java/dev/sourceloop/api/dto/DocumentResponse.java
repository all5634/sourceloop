package dev.sourceloop.api.dto;

public record DocumentResponse(
        long id,
        String title,
        String url,
        String canonicalUrl,
        String sourceType,
        String lang,
        int charCount,
        String status,
        String createdAt,
        String fetchedAt) {
}
