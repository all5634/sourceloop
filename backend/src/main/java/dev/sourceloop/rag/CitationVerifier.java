package dev.sourceloop.rag;

import java.text.Normalizer;

import org.springframework.stereotype.Component;

/**
 * 引用核验：判断模型给的 quote 是否真的是对应片段的原文子串。
 *
 * 这是整个项目里唯一"确定性"的引用判定 —— 不调模型、不打分、可复现。
 * 归一化只做两件事：NFKC（全角转半角，兼容模型把中文标点写成 ASCII）和
 * 空白压缩（模型常在换行处改变空格）。除此之外逐字比对。
 *
 * 比 NFKC + 去空白更宽松的匹配（编辑距离、模糊匹配）会引入假阳性，
 * 那是 M5 的对照实验要回答的问题，不是这里悄悄放宽的理由。
 */
@Component
public class CitationVerifier {

    public Verification verify(String quote, String chunkContent) {
        if (quote == null || quote.isBlank()) {
            return new Verification(false, "empty_quote");
        }
        if (chunkContent == null) {
            return new Verification(false, "chunk_missing");
        }

        String needle = normalize(quote);
        if (needle.isEmpty()) {
            return new Verification(false, "empty_quote");
        }

        String haystack = normalize(chunkContent);
        if (needle.length() > haystack.length()) {
            return new Verification(false, "not_found");
        }

        return haystack.contains(needle)
                ? new Verification(true, null)
                : new Verification(false, "not_found");
    }

    static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC)
                .replaceAll("\\s+", " ")
                .strip();
    }

    /** note 为空表示通过；不为空时记录失败原因，供错误分析使用。 */
    public record Verification(boolean verified, String note) {
    }
}
