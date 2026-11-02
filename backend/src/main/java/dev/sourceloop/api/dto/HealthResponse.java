package dev.sourceloop.api.dto;

/**
 * model / chunkTarget / chunkMax 一起暴露，是为了让评估脚本能自动记录本次运行的配置。
 * 配置靠人记在文档里，迟早会对不上；从接口读出来写进 run.json 才靠得住。
 */
public record HealthResponse(
        String status,
        long documents,
        String version,
        String model,
        int chunkTarget,
        int chunkMax) {
}
