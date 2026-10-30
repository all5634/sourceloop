package dev.sourceloop.document;

import java.util.List;
import java.util.Optional;

import dev.sourceloop.persistence.ChunkRepository;
import dev.sourceloop.persistence.DocumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocumentService {

    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final TextChunker chunker;
    private final ChineseTokenizer tokenizer;

    public DocumentService(
            DocumentRepository documents,
            ChunkRepository chunks,
            TextChunker chunker,
            ChineseTokenizer tokenizer) {
        this.documents = documents;
        this.chunks = chunks;
        this.chunker = chunker;
        this.tokenizer = tokenizer;
    }

    /**
     * 写入资料并建立索引。
     *
     * 三层判定，顺序不能变：
     * 1. content_hash 已存在 → 409，同一篇内容不重复入库；
     * 2. canonical_url 已存在但内容变了 → 覆盖并重建索引（文章更新过）；
     * 3. 都没有 → 新建。
     */
    @Transactional
    public long create(DocumentRepository.NewDocument input) {
        Optional<Document> sameContent = documents.findByContentHash(input.contentHash());
        if (sameContent.isPresent()) {
            throw new DuplicateDocumentException(sameContent.get().id(), sameContent.get().title());
        }

        Optional<Document> sameUrl = input.canonicalUrl() == null
                ? Optional.empty()
                : documents.findByCanonicalUrl(input.canonicalUrl());

        long id;
        if (sameUrl.isPresent()) {
            id = sameUrl.get().id();
            documents.updateContent(id, input);
            // 显式删片段，让 AFTER DELETE 触发器同步清掉 FTS 行；
            // 依赖外键级联删除则不一定触发触发器。
            chunks.deleteByDocumentId(id);
        } else {
            id = documents.insert(input);
        }

        reindex(id, input.content());
        return id;
    }

    public Document get(long id) {
        return documents.findById(id).orElseThrow(() -> new DocumentNotFoundException(id));
    }

    public List<DocumentSummary> list(int limit, Long beforeId) {
        return documents.list(limit, beforeId);
    }

    @Transactional
    public void delete(long id) {
        if (documents.findById(id).isEmpty()) {
            throw new DocumentNotFoundException(id);
        }
        chunks.deleteByDocumentId(id);
        documents.deleteById(id);
    }

    public long count() {
        return documents.count();
    }

    private void reindex(long documentId, String content) {
        for (ChunkDraft draft : chunker.split(content)) {
            String tokens = tokenizer.indexText(draft.content());
            int tokenCount = tokens.isEmpty() ? 0 : tokens.split(" ").length;
            chunks.insert(documentId, draft, tokens, tokenCount);
        }
    }
}
