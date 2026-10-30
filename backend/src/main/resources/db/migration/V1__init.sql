-- SourceLoop V1：资料、片段、全文索引，以及为 M3/M5 预留的问答与实验表。
-- 与 docs/schema.md 保持一致；改字段先改文档，再改这个脚本。
-- 注意：schema_version 由 SchemaMigrator 负责创建，不在这里。

-- ---------------------------------------------------------------- documents
CREATE TABLE documents (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    title         TEXT    NOT NULL,
    url           TEXT,
    canonical_url TEXT,
    source_type   TEXT    NOT NULL DEFAULT 'web'
                          CHECK (source_type IN ('web', 'paste', 'pdf')),
    content       TEXT    NOT NULL,
    content_hash  TEXT    NOT NULL,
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

-- -------------------------------------------------------------------- chunks
CREATE TABLE chunks (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    document_id    INTEGER NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
    chunk_index    INTEGER NOT NULL,
    content        TEXT    NOT NULL,
    content_tokens TEXT    NOT NULL,
    start_offset   INTEGER NOT NULL,
    end_offset     INTEGER NOT NULL,
    token_count    INTEGER,
    UNIQUE (document_id, chunk_index)
);

CREATE INDEX ix_chunks_document ON chunks(document_id);

-- --------------------------------------------------------------- 全文索引
-- external content 模式：正文只存在 chunks 里，FTS 表只存分词结果。
CREATE VIRTUAL TABLE chunks_fts USING fts5(
    content_tokens,
    content       = 'chunks',
    content_rowid = 'id',
    tokenize      = 'unicode61 remove_diacritics 2'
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

-- ------------------------------------------------------- conversations / messages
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

-- ------------------------------------------------------------------- answers
CREATE TABLE answers (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    message_id     INTEGER NOT NULL UNIQUE REFERENCES messages(id) ON DELETE CASCADE,
    model          TEXT    NOT NULL,
    prompt_version TEXT    NOT NULL,
    retriever      TEXT    NOT NULL,
    top_k          INTEGER NOT NULL,
    tokens_in      INTEGER,
    tokens_out     INTEGER,
    latency_ms     INTEGER,
    refused        INTEGER NOT NULL DEFAULT 0,
    created_at     TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

-- ------------------------------------------------------------- claims / citations
CREATE TABLE claims (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    answer_id   INTEGER NOT NULL REFERENCES answers(id) ON DELETE CASCADE,
    claim_index INTEGER NOT NULL,
    text        TEXT    NOT NULL,
    supported   INTEGER NOT NULL DEFAULT 0,
    UNIQUE (answer_id, claim_index)
);

CREATE TABLE citations (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    claim_id      INTEGER NOT NULL REFERENCES claims(id) ON DELETE CASCADE,
    chunk_id      INTEGER NOT NULL REFERENCES chunks(id) ON DELETE CASCADE,
    quote         TEXT    NOT NULL,
    verified      INTEGER NOT NULL DEFAULT 0,
    verify_method TEXT    NOT NULL DEFAULT 'substring',
    verify_note   TEXT,
    created_at    TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

CREATE INDEX ix_citations_claim ON citations(claim_id);
CREATE INDEX ix_citations_chunk ON citations(chunk_id);

-- ------------------------------------------------------------- evaluation_runs
CREATE TABLE evaluation_runs (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    name            TEXT    NOT NULL,
    dataset_version TEXT    NOT NULL,
    config_json     TEXT    NOT NULL,
    metrics_json    TEXT,
    status          TEXT    NOT NULL DEFAULT 'pending'
                            CHECK (status IN ('pending', 'running', 'done', 'failed')),
    error           TEXT,
    started_at      TEXT,
    finished_at     TEXT,
    created_at      TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);

-- ------------------------------------------------------------ retrieval_records
CREATE TABLE retrieval_records (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    answer_id  INTEGER REFERENCES answers(id) ON DELETE CASCADE,
    run_id     INTEGER REFERENCES evaluation_runs(id) ON DELETE CASCADE,
    chunk_id   INTEGER NOT NULL REFERENCES chunks(id) ON DELETE CASCADE,
    retriever  TEXT    NOT NULL,
    rank       INTEGER NOT NULL,
    score      REAL,
    score_kind TEXT,
    created_at TEXT    NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
    CHECK (answer_id IS NOT NULL OR run_id IS NOT NULL)
);

CREATE INDEX ix_retrieval_answer ON retrieval_records(answer_id, rank);
CREATE INDEX ix_retrieval_run    ON retrieval_records(run_id, rank);
