"""SourceLoop 检索与引用评估。

用法：
    python evaluation/runner.py --api http://127.0.0.1:8080

做的事：
    1. 把 datasets/corpus 下的语料写进后端（按 content hash 去重，可反复执行）
    2. 对每道题分别调用 /api/search 与 /api/chat/sync
    3. 计算检索指标、引用指标、拒答指标，写 results/<时间戳>/ 下的 json 与 md

只用标准库，不需要 pip install。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

from metrics import (
    contains_quote,
    keyword_recall,
    mean,
    normalize,
    ratio,
    recall_at_k,
    reciprocal_rank,
)

ROOT = Path(__file__).resolve().parent
DEFAULT_DATASET = ROOT / "datasets" / "tech-zh-v2.jsonl"
DEFAULT_CORPUS = ROOT / "datasets" / "corpus"


def http_json(method: str, url: str, payload: dict | None = None, timeout: int = 120):
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    request = urllib.request.Request(
        url,
        data=data,
        method=method,
        headers={"Content-Type": "application/json", "Accept": "application/json"},
    )
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            body = response.read().decode("utf-8")
            return response.status, json.loads(body) if body else {}
    except urllib.error.HTTPError as error:
        body = error.read().decode("utf-8", errors="replace")
        try:
            return error.code, json.loads(body)
        except json.JSONDecodeError:
            return error.code, {"raw": body}


def seed_corpus(api: str, corpus_dir: Path) -> list[str]:
    """把语料写进后端。已存在（409）视为成功，保证可重复执行。"""
    seeded: list[str] = []

    for path in sorted(corpus_dir.glob("*.md")):
        content = path.read_text(encoding="utf-8")
        digest = hashlib.sha256(content.encode("utf-8")).hexdigest()
        payload = {
            "title": path.stem,
            "url": f"https://sourceloop.local/corpus/{path.stem}",
            "canonicalUrl": f"https://sourceloop.local/corpus/{path.stem}",
            "content": content,
            "contentHash": digest,
            "sourceType": "paste",
            "lang": "zh-CN",
        }
        status, body = http_json("POST", f"{api}/api/documents", payload)
        if status not in (201, 409):
            raise RuntimeError(f"写入语料失败 {path.name}: {status} {body}")
        seeded.append(path.stem)

    return seeded


def reset_documents(api: str) -> int:
    """清空资料库。改切分参数后必须调用 —— 内容哈希没变，不删就不会重建索引。"""
    _, page = http_json("GET", f"{api}/api/documents?limit=100")
    deleted = 0
    for item in page.get("items", []):
        status, _ = http_json("DELETE", f"{api}/api/documents/{item['id']}")
        if status == 204:
            deleted += 1
    return deleted


def ensure_corpus_only(api: str, titles: set[str]) -> None:
    """库里混进别的资料就不出数 —— 被污染的指标比没有指标更糟。"""
    _, page = http_json("GET", f"{api}/api/documents?limit=100")
    extras = [item["title"] for item in page.get("items", []) if item["title"] not in titles]

    if not extras:
        return

    print("数据库里有语料之外的资料，指标会被污染：")
    for title in extras[:5]:
        print("  -", title)
    print("请用评估专用库启动后端：--spring.profiles.active=eval")
    raise SystemExit(2)


def load_dataset(path: Path) -> list[dict]:
    questions = []
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line:
            questions.append(json.loads(line))
    return questions


def validate_gold(question: dict, corpus: dict[str, str]) -> list[str]:
    """黄金引文必须能在语料里逐字找到，否则这条标注是错的。"""
    problems = []
    for item in question.get("evidence", []):
        doc = item["doc"]
        if doc not in corpus:
            problems.append(f"{question['id']}: 语料里没有 {doc}")
            continue
        if not contains_quote(corpus[doc], item["quote"]):
            problems.append(f"{question['id']}: 引文不在 {doc} 里 —— {item['quote'][:24]}…")
    return problems


def evaluate_question(api: str, question: dict, k: int, with_chat: bool, rewrite: bool = False) -> dict:
    encoded = urllib.parse.quote(question["question"])
    suffix = "&rewrite=true" if rewrite else ""
    _, search = http_json("GET", f"{api}/api/search?q={encoded}&k={k}{suffix}")
    hits = search.get("hits", [])

    evidence = question.get("evidence", [])
    relevance = [
        any(hit["title"] == item["doc"] and contains_quote(hit.get("content"), item["quote"])
            for item in evidence)
        for hit in hits
    ]

    record = {
        "id": question["id"],
        "type": question["type"],
        "question": question["question"],
        "rewritten": search.get("rewrittenQuery"),
        "retrieved": [
            {"rank": hit["rank"], "title": hit["title"], "relevant": relevant,
             "preview": normalize(hit.get("content"))[:40]}
            for hit, relevant in zip(hits, relevance)
        ],
        "recall@1": recall_at_k(relevance, 1),
        "recall@3": recall_at_k(relevance, 3),
        "recall@5": recall_at_k(relevance, 5),
        "rr": reciprocal_rank(relevance),
        "gold_count": len(evidence),
        "gold_found": sum(
            1 for item in evidence
            if any(hit["title"] == item["doc"] and contains_quote(hit.get("content"), item["quote"])
                   for hit in hits)
        ),
    }

    if with_chat:
        _, chat = http_json("POST", f"{api}/api/chat/sync", {"question": question["question"]})
        claims = chat.get("claims", []) or []
        citations = [citation for claim in claims for citation in claim.get("citations", [])]

        grounded = 0
        for citation in citations:
            if any(citation.get("title") == item["doc"]
                   and contains_quote(citation.get("content"), item["quote"])
                   for item in evidence):
                grounded += 1

        record.update({
            "refused": bool(chat.get("refused")),
            "answer": chat.get("answer", ""),
            "model": chat.get("model"),
            "prompt_version": chat.get("promptVersion"),
            "citations": len(citations),
            "verified": sum(1 for citation in citations if citation.get("verified")),
            "evidence_grounded": grounded,
            "keyword_recall": keyword_recall(chat.get("answer", ""), question.get("keywords", [])),
            "latency_ms": chat.get("latencyMs"),
        })

    return record


def aggregate(records: list[dict], with_chat: bool) -> dict:
    def block(subset: list[dict]) -> dict:
        """检索指标只在有黄金证据的题上计算 —— 不可答题本来就没有答案可召回。"""
        answerable = [record for record in subset if record["gold_count"] > 0]

        result = {"questions": len(subset), "answerable": len(answerable)}

        if answerable:
            result.update({
                "recall@1": mean([record["recall@1"] for record in answerable]),
                "recall@3": mean([record["recall@3"] for record in answerable]),
                "recall@5": mean([record["recall@5"] for record in answerable]),
                "mrr": mean([record["rr"] for record in answerable]),
            })

        if with_chat:
            citations = sum(record["citations"] for record in subset)
            verified = sum(record["verified"] for record in subset)
            grounded = sum(record["evidence_grounded"] for record in subset)
            keywords = [record["keyword_recall"] for record in subset
                        if record.get("keyword_recall") is not None]

            result.update({
                "citations": citations,
                "citation_validity": ratio(verified, citations),
                "evidence_precision": ratio(grounded, citations),
                "keyword_recall": mean(keywords) if keywords else None,
            })

        refused = [record for record in subset if record["type"] == "unanswerable" and "refused" in record]
        if refused:
            result["refusal_accuracy"] = ratio(sum(1 for record in refused if record["refused"]), len(refused))

        return result

    by_type = {}
    for question_type in sorted({record["type"] for record in records}):
        by_type[question_type] = block([r for r in records if r["type"] == question_type])

    overall = block(records)

    return {"overall": overall, "by_type": by_type}


def render_report(run: dict) -> str:
    lines = [
        "# 评估报告",
        "",
        f"- 数据集：`{run['dataset']}`（{len(run['questions'])} 题）",
        f"- 语料：{len(run['corpus'])} 篇",
        f"- 检索器：`{run['retriever']}`，k = {run['k']}",
        f"- 切分：target {run.get('chunk_target')} / max {run.get('chunk_max')}",
        f"- 温度：{run.get('temperature')}",
        f"- 模型：`{run['model']}`，提示词版本 `{run['prompt_version']}`",
        f"- 时间：{run['started_at']}",
    ]

    for warning in run["warnings"]:
        lines.append(f"- ⚠️ {warning}")

    overall = run["aggregate"]["overall"]
    lines += [
        "",
        "## 总体",
        "",
        "| 指标 | 数值 |",
        "| --- | --- |",
        f"| Recall@1 | {overall['recall@1']:.3f} |",
        f"| Recall@3 | {overall['recall@3']:.3f} |",
        f"| Recall@5 | {overall['recall@5']:.3f} |",
        f"| MRR | {overall['mrr']:.3f} |",
    ]

    if "citation_validity" in overall:
        lines += [
            f"| 引用有效率 | {overall['citation_validity']:.3f} |",
            f"| 证据命中率 | {overall['evidence_precision']:.3f} |",
            f"| 关键词覆盖 | {(overall['keyword_recall'] or 0):.3f} |",
            f"| 拒答准确率 | {overall.get('refusal_accuracy', 0):.3f} |",
        ]

    lines += ["", "## 按题型", "", "| 题型 | 题数 | Recall@3 | Recall@5 | MRR | 拒答率 |", "| --- | --- | --- | --- | --- | --- |"]
    for question_type, block in run["aggregate"]["by_type"].items():
        recall3 = f"{block['recall@3']:.3f}" if "recall@3" in block else "—"
        recall5 = f"{block['recall@5']:.3f}" if "recall@5" in block else "—"
        mrr = f"{block['mrr']:.3f}" if "mrr" in block else "—"
        refusal = f"{block['refusal_accuracy']:.3f}" if "refusal_accuracy" in block else "—"
        lines.append(f"| {question_type} | {block['questions']} | {recall3} | {recall5} | {mrr} | {refusal} |")

    lines += ["", "## 错题", "", "| 题号 | 题型 | Recall@5 | MRR | 说明 |", "| --- | --- | --- | --- | --- |"]
    misses = [record for record in run["questions"]
              if record["gold_count"] > 0 and record["recall@5"] == 0]
    for record in misses:
        lines.append(
            f"| {record['id']} | {record['type']} | 0 | 0 | {record['question'][:28]} |"
        )
    if not misses:
        lines.append("| — | — | — | — | 本期全部命中 |")

    lines += ["", "> 报告由 `evaluation/runner.py` 生成，原始数据见同目录 `run.json`。", ""]
    return "\n".join(lines)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--api", default="http://127.0.0.1:8080")
    parser.add_argument("--dataset", default=str(DEFAULT_DATASET))
    parser.add_argument("--corpus", default=str(DEFAULT_CORPUS))
    parser.add_argument("--k", type=int, default=5)
    parser.add_argument("--no-seed", action="store_true", help="不写入语料，直接用库里已有的")
    parser.add_argument("--reset", action="store_true", help="先清空资料库再写入（改切分参数后必用）")
    parser.add_argument("--rewrite", action="store_true", help="检索前先用模型改写查询")
    parser.add_argument("--no-chat", action="store_true", help="只测检索，不调用问答")
    parser.add_argument("--allow-extra-docs", action="store_true", help="允许库里存在语料之外的资料（指标会被污染）")
    args = parser.parse_args()

    corpus_dir = Path(args.corpus)
    _, health = http_json("GET", f"{args.api}/api/health")
    chunk_target = health.get("chunkTarget")
    chunk_max = health.get("chunkMax")
    temperature = health.get("temperature")
    print(f"后端配置：model={health.get('model')} chunk={chunk_target}/{chunk_max} temp={temperature}")

    if args.reset:
        removed = reset_documents(args.api)
        print(f"已清空资料库：{removed} 篇")

    if not args.no_seed:
        seeded = seed_corpus(args.api, corpus_dir)
        print(f"语料已就绪：{len(seeded)} 篇")

    corpus = {path.stem: path.read_text(encoding="utf-8") for path in corpus_dir.glob("*.md")}
    questions = load_dataset(Path(args.dataset))

    if not args.allow_extra_docs:
        ensure_corpus_only(args.api, set(corpus.keys()))

    problems = [problem for question in questions for problem in validate_gold(question, corpus)]
    if problems:
        print("标注有误：")
        for problem in problems:
            print("  -", problem)
        return 1

    print(f"开始评估：{len(questions)} 题，k={args.k}")
    records = []
    for question in questions:
        record = evaluate_question(args.api, question, args.k, not args.no_chat, args.rewrite)
        records.append(record)
        print(f"  {record['id']} recall@5={record['recall@5']:.0f} rr={record['rr']:.2f}")

    with_chat = not args.no_chat
    sample = next((record for record in records if record.get("model")), {})
    model = health.get("model") or sample.get("model", "n/a")
    prompt_version = sample.get("prompt_version", "n/a")

    warnings = []
    if str(model).startswith("fake"):
        warnings.append(
            "当前模型是确定性假模型：它逐字复制原文，引用有效率必然接近 1.0，"
            "证据命中率与关键词覆盖只反映它摘了哪些片段，不是引用质量结论；"
            "拒答指标同样不具参考性。检索指标不受影响。"
        )
    if len(corpus) < 20:
        warnings.append(
            f"语料只有 {len(corpus)} 篇，Recall 接近 1 是预期结果，不能外推到真实资料库；"
            "语料扩容后必须重跑基线，否则数字没有可比性。"
        )

    started_at = datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds")
    run = {
        "dataset": Path(args.dataset).name,
        "k": args.k,
        "retriever": "fts",
        "rewrite": args.rewrite,
        "model": model,
        "prompt_version": prompt_version,
        "chunk_target": chunk_target,
        "chunk_max": chunk_max,
        "temperature": temperature,
        "started_at": started_at,
        "corpus": sorted(corpus.keys()),
        "warnings": warnings,
        "questions": records,
        "aggregate": aggregate(records, with_chat),
    }

    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    output_dir = ROOT / "results" / stamp
    output_dir.mkdir(parents=True, exist_ok=True)
    (output_dir / "run.json").write_text(json.dumps(run, ensure_ascii=False, indent=2), encoding="utf-8")
    (output_dir / "report.md").write_text(render_report(run), encoding="utf-8")

    overall = run["aggregate"]["overall"]
    print()
    print(f"Recall@1 {overall['recall@1']:.3f} | Recall@3 {overall['recall@3']:.3f} | "
          f"Recall@5 {overall['recall@5']:.3f} | MRR {overall['mrr']:.3f}")
    if "citation_validity" in overall:
        print(f"引用有效率 {overall['citation_validity']:.3f} | 证据命中率 {overall['evidence_precision']:.3f} | "
              f"拒答准确率 {overall.get('refusal_accuracy', 0):.3f}")
    print(f"结果已写入 {output_dir}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
