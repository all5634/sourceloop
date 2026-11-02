package dev.sourceloop.api.dto;

import java.util.List;

/**
 * rewrittenQuery 为 null 表示没做改写；非 null 时它是实际拿去检索的那句话，
 * 评估脚本据此核对改写是否偏离原意。
 */
public record SearchResponse(
        String retriever,
        String query,
        String rewrittenQuery,
        List<SearchHitResponse> hits) {
}
