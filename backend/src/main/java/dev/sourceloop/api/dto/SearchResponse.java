package dev.sourceloop.api.dto;

import java.util.List;

public record SearchResponse(String retriever, String query, List<SearchHitResponse> hits) {
}
