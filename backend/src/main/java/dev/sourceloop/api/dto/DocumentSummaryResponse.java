package dev.sourceloop.api.dto;

public record DocumentSummaryResponse(
        long id,
        String title,
        String url,
        String createdAt,
        int charCount,
        int chunkCount) {
}
