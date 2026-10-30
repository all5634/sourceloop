package dev.sourceloop.api.dto;

public record SearchHitResponse(
        long chunkId,
        long documentId,
        String title,
        String url,
        String content,
        int startOffset,
        int endOffset,
        int rank,
        Double score,
        String scoreKind) {
}
