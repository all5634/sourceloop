# 架构与关键决策

## 1. 目标与非目标

**目标**：围绕「资料 → 证据 → 结论 → 验证」建立一条完整、可复现的工作流。每个重要结论都能追溯到原文，且追溯关系可以被程序核验。

**非目标（v1 明确不做）**：

- 不做通用问答助手。没有资料支撑的问题，应该拒答而不是靠模型记忆作答。
- 不做多用户 / 多租户 / 权限体系。单用户本地运行。
- 不做微服务、K8s、消息队列、Redis。这些在单机场景下只增加交付风险。
- 不做向量检索的「先上再说」。接口先定，实现按实验结论决定。

## 2. 分层与模块边界

逻辑分层，物理上是一个进程（模块化单体）。

```
┌─────────────────────────────────────────────────┐
│ extension/   WXT + React  (popup / sidepanel)    │
└───────────────────────┬─────────────────────────┘
                        │ HTTP + SSE (JSON)
┌───────────────────────▼─────────────────────────┐
│ backend/  Spring Boot                            │
│                                                  │
│  api/          控制器、DTO、错误码                │
│  rag/          问答编排、提示词、引用核验         │
│  agent/        (M4, stretch) 问题拆解、工具调用   │
│  retrieval/    Retriever 接口 + fts/hybrid 实现   │
│  document/     采集入库、解析、切分                │
│  evaluation/   评估任务与指标落库                 │
│  persistence/  SQL、仓储、迁移                    │
└───────────────────────┬─────────────────────────┘
                        │
              SQLite (WAL) + FTS5  +  外部 LLM API
```

**依赖方向（只允许向内）**：`api → rag → retrieval → persistence`；`document → persistence`；`agent → retrieval`。

三条边界规则，违反任意一条都说明设计开始烂了：

1. `retrieval` 不知道 `rag` 的存在；它只回答「哪些片段相关」，不关心怎么组装答案。
2. `agent` 只能通过 `Retriever` 和 `document` 的公开接口取数据，不许直接写 SQL。
3. `persistence` 里没有业务判断，只有查询与映射。

## 3. 数据流与落库点

每一步都必须留下可回溯的记录，否则评估无从下手。

| 步骤 | 动作 | 落库 |
| --- | --- | --- |
| 1 采集 | 扩展提取标题、URL、正文 | `documents`（`status=pending`，`content_hash` 去重） |
| 2 清洗切分 | 去噪、按段落切块、中文分词 | `chunks`（`content`、`content_tokens`、`start_offset`/`end_offset`） |
| 3 建索引 | 写入 FTS5 | `chunks_fts`（触发器同步） |
| 4 检索证据 | 按问题召回片段 | `retrieval_records`（`retriever`、`rank`、`score`、`score_kind`） |
| 5 生成回答 | 拼提示词、调用模型 | `answers`（`model`、`prompt_version`、`tokens_*`、`latency_ms`） |
| 6 核验引用 | 逐条校验 quote | `citations`（`quote`、`verified`、`verify_method`） |

注意步骤 6 的位置：**引用核验不是「最后看一眼」，而是流水线的一环**。核验结果进库，才能统计引用准确率，也才能把失败样本拿来做错误分析。

## 4. 关键决策

### D1 · 模块化单体

一个 Spring Boot 进程，包内分层。**理由**：8 周、每周 8–10 小时的预算下，拆分服务的时间成本全部转化为交付风险。**何时改**：只有当某一模块出现独立的伸缩需求或独立的部署节奏时才拆，目前没有任何证据支持。

### D2 · 持久层用 `JdbcClient` / Spring Data JDBC，不用 JPA

**理由**：SQLite + FTS5 的组合与 JPA 冲突明显 —— FTS5 是虚拟表，没有常规主键实体可映射；方言不支持 `MATCH`；实体图在「chunk 包含大段文本」时还会带来无谓的脏检查开销。手写 SQL 在这个规模下更快也更清楚。

**代价**：要自己写映射。用 `JdbcClient` + `record` 可以把代价压到很低。

**配套**：Flyway 管 schema 版本，SQL 文件放在 `src/main/resources/db/migration`。

### D3 · SQLite 运行参数固定

```properties
spring.datasource.hikari.maximum-pool-size=1   # 单写者，避免 SQLITE_BUSY
spring.datasource.url=jdbc:sqlite:./data/sourceloop.db?journal_mode=WAL&busy_timeout=5000&foreign_keys=on
```

**理由**：SQLite 同一时刻只允许一个写事务。连接池大于 1 不会提高写吞吐，只会把「偶发 `SQLITE_BUSY`」变成「随机报错」。WAL 让读不阻塞写，恰好符合「扩展在写入、界面在读列表」的访问模式。

**注意**：连接池设为 1 后，长事务会阻塞所有查询。所以问答流程中的**模型调用必须在事务外**，只有落库那一小段进事务。

### D4 · 中文检索：jieba 预分词 + FTS5 `unicode61`

**理由**：FTS5 自带分词器对中文是致命的 —— `unicode61` 把一整段连续汉字当成**一个 token**，检索「向量检索」匹配不到任何东西；`trigram` 能救，但要求查询至少 3 个字符，两个字的词（「召回」「重排」）直接失效。

**做法**：入库时把 `chunk.content` 用 jieba 切成空格分隔的 `content_tokens`，FTS5 只索引这一列，原文仍完整保留在 `content` 里。检索时对 query 做同样分词。

**代价**：分词器版本成为实验结果的一个变量，必须记录进 `evaluation_runs.config_json`，否则不同批次实验不可比。

**备选**：`tokenize='trigram'`，零依赖，但两字查询失效 —— 作为 fallback 保留，不作为主方案。

### D5 · 问答接口 v1 就用 SSE

**理由**：同步 JSON 接口在前端只是「转圈等 20 秒」；改成流式意味着前端状态机、错误处理、引用渲染时机全部重写。现在做，成本是一个 controller；以后做，成本是一次重写。

**契约**：`POST /api/chat` 返回 `text/event-stream`，事件序列 `meta` → `token`* → `citations` → `done`。评估走同一个 service 的同步方法，不经过 SSE。

### D6 · 检索方法在运行时选择

`Retriever` 接口 + 请求参数 `retriever=fts|vector|hybrid`。**理由**：这是 M5 能成立的前提 —— Python 侧的对照实验只改请求参数，不改 Java 代码、不重新编译、不用重启服务。配置随实验落库，实验结果才有可比性。

### D7 · 引用用「子串核验」而不是让模型自评

**做法**：要求模型按「结论句 + 原文引文」的形式给出引用；返回后校验 `quote` 是否为对应 `chunk.content` 的子串（先做空白归一化）。是则 `verified=1`，否则 `verified=0` 并保留该条记录。

**理由**：这是一个**确定性、可复现、零成本**的判定。让另一个模型打分，会引入不可复现的评估噪声，正好违背项目目标。语义层面的「这句引文是否真的支持该结论」才需要人工标注，这部分在 M5 单独做，并报告标注者间一致性。

### D8 · v1 只做 Chrome MV3

**理由**：侧边栏依赖 `sidePanel` API，Firefox 没有等价物。保留 `build:firefox` 脚本会让仓库「看起来跨浏览器、实际是坏的」，比明确不支持更糟。

### D9 · 扩展侧用 outbox 队列

采集请求失败（后端未启动 / 超时）不丢弃，写入 `storage.local` 队列并按退避重试。**理由**：静默失败是这类工具最常见的「不可用感」来源，而实现成本只有一个队列和一次重试。

## 5. 引用核验的具体机制

模型输出约定为结构化 JSON，每个结论必须带 `chunk_id` 和 `quote`：

```json
{
  "claims": [
    { "text": "HNSW 的构建时间随数据量增长较快。", "citations": [{ "chunk_id": 42, "quote": "HNSW 构建索引的时间复杂度..." }] }
  ],
  "insufficient_evidence": false
}
```

校验流程：

1. `quote` 在 `chunk.content` 中出现（归一化连续空白与全半角后比较）→ `verified=1`；
2. 不出现 → `verified=0`，记入 `citations`，前端显示为「未通过校验」，但**不删除**；
3. 结论没有任何有效引用 → 该条结论标记为「无证据」，参与「无证据结论率」统计。

这三类记录同时是产品功能和实验数据，不需要两套代码。

## 6. 检索器接口

```java
public interface Retriever {
    String name();                          // fts | vector | hybrid
    List<Hit> search(String query, int topK);
}

public record Hit(long chunkId, double score, String scoreKind) {}
```

`scoreKind` 存在的原因：不同检索器的分数语义不同（BM25 无上界、cosine 归一化、RRF 是排名融合），混在一起排序或比较是错的。**跨方法比较只能通过指标，不能通过分数。**

## 7. 接口契约（已实现部分）

| 接口 | 状态 | 说明 |
| --- | --- | --- |
| `POST /api/documents` | 已实现 | 新增资料，三层去重 |
| `GET /api/documents` | 已实现 | 列表，游标分页（`limit` + `beforeId`） |
| `GET /api/documents/{id}` | 已实现 | 详情 |
| `DELETE /api/documents/{id}` | 已实现 | 先删片段（触发 FTS 清理）再删资料 |
| `GET /api/search?q=&k=` | 已实现 | 纯检索，返回片段与来源，不调用模型 |
| `POST /api/chat` | 已实现 | SSE 问答 |
| `POST /api/chat/sync` | 已实现 | 同步问答，测试与 M5 评估用 |
| `GET /api/conversations` | 已实现 | 会话列表，最新在前，带消息数 |
| `GET /api/conversations/{id}` | 已实现 | 回看会话；引用按库内记录还原，不重新核验 |
| `POST /api/evaluations` | 未实现 | M5 |

错误约定：统一 `{ "code", "message", "details" }`；`409` 表示内容重复（`content_hash` 已存在），前端应提示「已收藏过」而不是报错。

`POST /api/documents` 的请求体（M1 已按此实现，客户端见 `extension/services/api.ts`）：

```json
{
  "title": "分布式系统笔记",
  "url": "https://example.com/posts/cap?utm_source=rss",
  "canonicalUrl": "https://example.com/posts/cap",
  "content": "清洗后的纯文本正文…",
  "contentHash": "sha256…",
  "sourceType": "web",
  "lang": "zh-CN",
  "fetchedAt": "2026-10-30T05:00:00.000Z"
}
```

| 响应 | 含义 | 扩展侧处理 |
| --- | --- | --- |
| `201 {"id": 1}` | 新建成功 | 出队，标记「已保存」 |
| `409 {"code":"DUPLICATE_DOCUMENT","existingId":1}` | 内容已存在 | 出队，标记「已存在」（不是错误） |
| `400 {"code":"VALIDATION_ERROR"}` | 字段缺失 | 重试 3 次后出队，标记「失败」 |
| 网络不可达 / 超时 | 后端未启动 | 保留在队列，按退避重试 |

CORS：扩展从 `chrome-extension://<id>` 发起请求，后端必须放行该 origin。开发期 `scripts/mock-backend.mjs` 用 `*`；接入 Spring Boot 时改为白名单，并给 manifest 固定 `key`，避免扩展 ID 随安装路径变化。

### 问答的事件契约

`POST /api/chat` 返回 `text/event-stream`，事件顺序固定：

| 事件 | 载荷 |
| --- | --- |
| `meta` | `conversationId`、`userMessageId`、`answerId`、`model`、`promptVersion`、`retriever`、`topK`、`hitCount` |
| `token` | `{ "text": "…" }`，可重复 |
| `citations` | claim 数组，每条含 `text`、`supported` 与 `citations[]`（`quote`、`verified`、`note`、`content`、`startOffset`、`endOffset`） |
| `done` | `answerId`、`refused`、`latencyMs`、`tokensIn`、`tokensOut` |
| `error` | `code`、`message` |

`citations` 在 `done` 之前发出，界面可以先渲染引用再收尾。落库发生在第一个事件之前 —— 前端拿到 `answerId` 时数据已经写完，不会出现「界面有、库里没有」。

**拒答不是异常**：检索为空时直接返回 `refused: true` 且不调用模型。让模型在空上下文上自由发挥，只会得到看起来很合理的编造。

模型调用必须在事务之外执行。连接池只有一个连接，把几十秒的模型延迟包进事务会让整个服务在这段时间里失去响应。

## 8. 演进边界

- **加向量检索**：新增 `retrieval/vector`，新增 `chunk_embeddings` 表，`Retriever` 注册一个实现。不动 `rag`。
- **拆服务**：仅当某个模块需要独立部署时才拆，届时 `Retriever` 已经是天然的服务边界。
- **换模型**：`answers.model` 已记录，切换模型不影响历史数据可比性。
- **接真实模型**：新增 `OpenAiCompatibleClient implements LlmClient`，用 `sourceloop.llm.provider=openai-compatible` 打开（`FakeLlmClient` 声明的是 `havingValue="fake"`，缺省生效）。配置 `base-url` / `api-key` / `model`，请求走 `/chat/completions`，把 system 与 user 两段拼成 messages，响应取 `choices[0].message.content` 交给 `AnswerParser`。`ChatService` 一行都不用改 —— 它只依赖接口，不依赖具体模型。
