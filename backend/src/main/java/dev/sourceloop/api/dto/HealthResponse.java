package dev.sourceloop.api.dto;

/** model 字段让调用方（和扩展的页脚）能确认当前接的是真模型还是假模型。 */
public record HealthResponse(String status, long documents, String version, String model) {
}
