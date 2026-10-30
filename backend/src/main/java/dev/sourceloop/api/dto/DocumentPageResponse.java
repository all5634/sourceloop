package dev.sourceloop.api.dto;

import java.util.List;

public record DocumentPageResponse(List<DocumentSummaryResponse> items, Long nextCursor, long total) {
}
