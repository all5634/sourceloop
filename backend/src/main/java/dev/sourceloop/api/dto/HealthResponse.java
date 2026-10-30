package dev.sourceloop.api.dto;

public record HealthResponse(String status, long documents, String version) {
}
