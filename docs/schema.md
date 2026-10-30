# 数据模型（v1 草案）

> 这份 DDL 是 M2/M3 的实现依据，落地时作为 Flyway `V1__init.sql` 提交。字段改动应当先改这份文档，再改迁移脚本。

## 1. 设计原则

- **单用户单库**，没有 `users` 表。开源项目的使用者各自跑一份本地库，用户隔离由文件系统完成，不引入权限模型。
- **不软删除**。删除资料就是真删，级联清掉 chunks 与引用。软删除在有引用的场景下会让「引用指向已删除内容」变成难查的脏数据。
- **时间统一存 ISO-8601 UTC 文本**（`2026-10-29T07:00:00.000Z`），SQLite 没有原生时间类型，文本可读且可排序。
- **主键用自增 INTEGER**。本地单库、无合并需求，UUID 只会让索引变大。
- **分数允许为空**。不同检索器的分数语义不同，强行填一个数会诱导错误比较。

## 2. 三条不变量

违反任意一条都说明数据已经不可信，必须在测试里覆盖：

1. **偏移量一致**：`chunks.content` 必须严格等于 `documents.content[start_offset, end_offset)`。这条让「点引用跳转到原文位置」成立。
2. **切分完备且不重叠**：同一文档的 chunks 按 `chunk_index` 升序排列后，`start_offset` 单调递增，且相邻块无重叠、无遗漏。
3. **核验结果只由核验流程写入**：`citations.verified` 不允许由模型输出直接决定。

## 3. DDL

### 3.1 documents

```sql
CREATE TABLE documents (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    title         TEXT    NOT NULL,
    url           TEXT,
    canonical_url TEXT,                       -- 规范化后的 URL，用于去重
    source_type   TEXT    NOT NULL DEFAULT 'web'
                          CHECK (source_type IN ('web', 'paste', 'pdf')),
    content       TEXT    NOT NULL,           -- 清洗后的纯文本正文
    content_hash  TEXT    NOT NULL,           -- sha256(content)
    lang          TEXT,
    char_count    INTEGER NOT NULL,
    status        TEXT    NOT NULL DEFAULT 'ready'
                          CHECK (status IN ('pending', 'ready', 'failed')),
    error         TEXT,
    fetched_at    TEXT,
    created_at    TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

CREATE UNIQUE INDEX ux_documents_hash      ON documents(content_hash);
CREATE UNIQUE INDEX ux_documents_canonical ON documents(canonical_url)
    WHERE canonical_url IS NOT NULL;
CREATE INDEX        ix_documents_created   ON documents(created_at DESC);
```

去重策略（两层，缺一不可）：

| 情况 | 判定 | 行为 |
| --- | --- | --- |
| `content_hash` 相同 | 内容完全一样，哪怕 URL 不同（转载、镜像、`?utm_source=`） | `409`，前端提示「已收藏」，并返回已有 `id` |
| `canonical_url` 相同但内容变了 | 同一篇文章更新过 | **覆盖**原记录：更新 `content`、重建 chunks、刷新引用失效标记 |
| 都不同 | 新资料 | 插入 |

`canonical_url` 的规范化规则：小写 scheme/host、去掉默认端口、去掉 `utm_*`/`fbclid`/`gclid` 等追踪参数、去掉末尾 `/`、保留其余 query 的排序后形式。

### 3.2 chunks

```sql
CREATE TABLE chunks (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    document_id    INTEGER NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
    chunk_index    INTEGER NOT NULL,
    content        TEXT    NOT NULL,          -- 原文片段，一字不改
    content_tokens TEXT    NOT NULL,          -- jieba 分词结果，空格分隔，仅供 FTS5
    start_offset   INTEGER NOT NULL,          -- 相对 documents.content 的字符偏移
    end_offset     INTEGER NOT NULL,
    token_count    INTEGER,
    UNIQUE (document_id, chunk_index)
);

CREATE INDEX ix_chunks_document ON chunks(document_id);
```

`content` 与 `content_tokens` 分开存是两个原因：检索质量依赖分词，而**展示给用户的引文必须是原文**，不能是带空格的分词结果。

### 3.3 全文索引（FTS5）

使用 external content 模式，避免正文存两份：

```sql
CREATE VIRTUAL TABLE chunks_fts USING fts5(
    content_tokens,
    content      = 'chunks',
    content_rowid = 'id',
    tokenize     = 'unicode61 remove_diacritics 2'
);

CREATE TRIGGER chunks_ai AFTER INSERT ON chunks BEGIN
    INSERT INTO chunks_fts(rowid, content_tokens) VALUES (new.id, new.content_tokens);
END;

CREATE TRIGGER chunks_ad AFTER DELETE ON chunks BEGIN
    INSERT INTO chunks_fts(chunks_fts, rowid, content_tokens)
    VALUES ('delete', old.id, old.content_tokens);
END;

CREATE TRIGGER chunks_au AFTER UPDATE ON chunks BEGIN
    INSERT INTO chunks_fts(chunks_fts, rowid, content_tokens)
    VALUES ('delete', old.id, old.content_tokens);
    INSERT INTO chunks_fts(rowid, content_tokens) VALUES (new.id, new.content_tokens);
END;
```

**注意**：external content 模式的删除必须走 `'delete'` 命令，直接 `DELETE FROM chunks_fts` 会损坏索引。这也是为什么用触发器而不是在应用层手动同步。

查询用 `bm25(chunks_fts)` 取分数，`score_kind = 'bm25'`。BM25 分数是无上界负数（越小越相关），落库时统一取正序排名，不把原始值当作可跨方法比较的相似度。

### 3.4 conversations / messages

```sql
CREATE TABLE conversations (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    title      TEXT    NOT NULL DEFAULT '未命名会话',
    created_at TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

CREATE TABLE messages (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    conversation_id INTEGER NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    role            TEXT    NOT NULL CHECK (role IN ('user', 'assistant')),
    content         TEXT    NOT NULL,
    created_at      TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

CREATE INDEX ix_messages_conversation ON messages(conversation_id, id);
```

### 3.5 answers（一次生成的运行元数据）

从 `messages` 里拆出来的理由：评估要看模型、提示词版本、Token、延迟、是否拒答。这些是「运行」的属性，不是「消息」的属性；塞进 `messages` 会让那张表承担两种职责。

```sql
CREATE TABLE answers (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    message_id     INTEGER NOT NULL UNIQUE REFERENCES messages(id) ON DELETE CASCADE,
    model          TEXT    NOT NULL,
    prompt_version TEXT    NOT NULL,
    retriever      TEXT    NOT NULL,          -- fts | vector | hybrid
    top_k          INTEGER NOT NULL,
    tokens_in      INTEGER,
    tokens_out     INTEGER,
    latency_ms     INTEGER,
    refused        INTEGER NOT NULL DEFAULT 0, -- 证据不足而拒答
    created_at     TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);
```

### 3.6 claims / citations（引用核验的最小单元）

```sql
CREATE TABLE claims (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    answer_id   INTEGER NOT NULL REFERENCES answers(id) ON DELETE CASCADE,
    claim_index INTEGER NOT NULL,
    text        TEXT    NOT NULL,
    supported   INTEGER NOT NULL DEFAULT 0,   -- 至少一条引用通过核验
    UNIQUE (answer_id, claim_index)
);

CREATE TABLE citations (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    claim_id      INTEGER NOT NULL REFERENCES claims(id) ON DELETE CASCADE,
    chunk_id      INTEGER NOT NULL REFERENCES chunks(id) ON DELETE CASCADE,
    quote         TEXT    NOT NULL,           -- 模型声称的原文引文
    verified      INTEGER NOT NULL DEFAULT 0,
    verify_method TEXT    NOT NULL DEFAULT 'substring',
    verify_note   TEXT,                       -- 失败原因：not_found / chunk_mismatch
    created_at    TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

CREATE INDEX ix_citations_claim ON citations(claim_id);
CREATE INDEX ix_citations_chunk ON citations(chunk_id);
```

`supported` 是冗余字段，由核验流程在写入 citations 后回填。冗余的理由是「无证据结论率」是核心指标，每次统计都去做 `EXISTS` 子查询不值得。

### 3.7 retrieval_records

```sql
CREATE TABLE retrieval_records (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    answer_id  INTEGER REFERENCES answers(id) ON DELETE CASCADE,
    run_id     INTEGER REFERENCES evaluation_runs(id) ON DELETE CASCADE,
    chunk_id   INTEGER NOT NULL REFERENCES chunks(id) ON DELETE CASCADE,
    retriever  TEXT    NOT NULL,
    rank       INTEGER NOT NULL,              -- 1-based
    score      REAL,                          -- 可空
    score_kind TEXT,                          -- bm25 | cosine | rrf
    created_at TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CHECK (answer_id IS NOT NULL OR run_id IS NOT NULL)
);

CREATE INDEX ix_retrieval_answer ON retrieval_records(answer_id, rank);
CREATE INDEX ix_retrieval_run    ON retrieval_records(run_id, rank);
```

`answer_id` 和 `run_id` 至少有一个：日常问答挂在 `answer_id` 上，离线评估挂在 `run_id` 上。这个 `CHECK` 保证不会有孤儿记录。

### 3.8 evaluation_runs

```sql
CREATE TABLE evaluation_runs (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    name            TEXT    NOT NULL,
    dataset_version TEXT    NOT NULL,         -- 例如 "tech-zh-v1@<git-sha>"
    config_json     TEXT    NOT NULL,         -- retriever、top_k、model、prompt_version、分词器版本
    metrics_json    TEXT,
    status          TEXT    NOT NULL DEFAULT 'pending'
                            CHECK (status IN ('pending', 'running', 'done', 'failed')),
    error           TEXT,
    started_at      TEXT,
    finished_at     TEXT,
    created_at      TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);
```

`config_json` 必须包含分词器版本。这是一个容易被忽略但会毁掉可复现性的变量：换了 jieba 词典，同样的问题会召回不同片段，而指标变化看起来像「方法改进」。

逐题结果不进库，落在 `evaluation/results/<run_id>.jsonl`。理由：逐题结果需要和参考答案、人工标注一起看，文件形式更便于 Python 分析与随仓库提交；DB 只存聚合指标。

## 4. 迁移与初始化

- 迁移脚本放 `backend/src/main/resources/db/migration`，命名沿用 Flyway 约定 `V<序号>__<说明>.sql`。
- `V1__init.sql` 包含上面全部 DDL。
- 执行器是 `dev.sourceloop.persistence.SchemaMigrator`：启动时按文件名顺序执行未应用的脚本，把版本与 SHA-256 校验和记进 `schema_version`。已应用的脚本被改动会直接启动失败。
- **为什么不用 Flyway**：Flyway 把 SQLite 支持从 core 拆到了 `flyway-database-nc-sqlite`，与 Spring Boot 管理的 Flyway 版本对齐很不稳定。单进程、单文件库的场景下，几十行的迁移器反而更容易验证。文件布局保持 Flyway 兼容，将来要换回去不用改脚本。
- 脚本由 `SqlScript` 切分，它跟踪 `BEGIN ... END` 深度，不会把 `CREATE TRIGGER` 从中间切断（Spring 自带的 `ScriptUtils` 会切坏）。
- FTS5 是 SQLite 的编译选项，`sqlite-jdbc` 内置的 SQLite 默认启用。启动时打印 `sqlite_version()` 与 `journal_mode`，出问题先看这两行。
- 数据库文件默认 `./data/sourceloop.db`，已在 `.gitignore` 中排除。

## 5. 暂不建的表

| 表 | 何时需要 |
| --- | --- |
| `chunk_embeddings` | 引入向量检索时 |
| `prompts` | 提示词需要在线编辑时（v1 用代码里的常量 + 版本号） |
| `tool_calls` | M4 agent 落地后 |
| `evaluation_items` | 逐题指标需要 SQL 聚合时（当前走 JSONL） |
| `document_versions` | 需要保留同一 URL 的历史版本时（当前是覆盖） |
