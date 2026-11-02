package dev.sourceloop.api.dto;

/**
 * 这几个字段是给评估脚本用的：把「本次运行用了什么模型、什么切分、什么温度」写在接口里，
 * run.json 就能自己记录配置。靠人手动写进报告，迟早会漏。
 */
public record HealthResponse(
        String status,
        long documents,
        String version,
        String model,
        int chunkTarget,
        int chunkMax,
        double temperature) {
}
