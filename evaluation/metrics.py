"""评估指标。纯函数，不读文件也不发请求，方便单独核对。"""

from __future__ import annotations

import unicodedata


def normalize(text: str | None) -> str:
    """与后端 CitationVerifier 保持一致：NFKC + 空白压缩。"""
    if not text:
        return ""
    return " ".join(unicodedata.normalize("NFKC", text).split()).strip()


def contains_quote(chunk_text: str | None, quote: str | None) -> bool:
    """引文是否出现在片段里。两边都先归一化。"""
    haystack = normalize(chunk_text)
    needle = normalize(quote)
    return bool(needle) and needle in haystack


def recall_at_k(ranked_relevance: list[bool], k: int) -> float:
    """前 k 条里只要有相关结果就算命中。"""
    return 1.0 if any(ranked_relevance[:k]) else 0.0


def reciprocal_rank(ranked_relevance: list[bool]) -> float:
    """第一个相关结果排名的倒数；没有相关结果时为 0。"""
    for index, relevant in enumerate(ranked_relevance, start=1):
        if relevant:
            return 1.0 / index
    return 0.0


def keyword_recall(answer: str, keywords: list[str]) -> float | None:
    """答案里出现的期望词比例。只是粗粒度代理，不是准确率。"""
    if not keywords:
        return None
    text = normalize(answer)
    hits = sum(1 for keyword in keywords if normalize(keyword) in text)
    return hits / len(keywords)


def mean(values: list[float]) -> float:
    return sum(values) / len(values) if values else 0.0


def ratio(numerator: int, denominator: int) -> float:
    return numerator / denominator if denominator else 0.0
