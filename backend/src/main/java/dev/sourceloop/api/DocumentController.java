package dev.sourceloop.api;

import java.util.List;

import dev.sourceloop.api.dto.CreateDocumentRequest;
import dev.sourceloop.api.dto.CreateDocumentResponse;
import dev.sourceloop.api.dto.DocumentPageResponse;
import dev.sourceloop.api.dto.DocumentResponse;
import dev.sourceloop.api.dto.DocumentSummaryResponse;
import dev.sourceloop.document.Document;
import dev.sourceloop.document.DocumentService;
import dev.sourceloop.document.DocumentSummary;
import dev.sourceloop.persistence.DocumentRepository;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {

    private static final int MAX_PAGE_SIZE = 100;

    private final DocumentService documents;

    public DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateDocumentResponse create(@Valid @RequestBody CreateDocumentRequest request) {
        String content = request.content();
        var input = new DocumentRepository.NewDocument(
                request.title().trim(),
                blankToNull(request.url()),
                blankToNull(request.canonicalUrl()),
                request.sourceType() == null ? "web" : request.sourceType(),
                content,
                request.contentHash(),
                blankToNull(request.lang()),
                content.length(),
                blankToNull(request.fetchedAt()));

        return new CreateDocumentResponse(documents.create(input));
    }

    @GetMapping
    public DocumentPageResponse list(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) Long beforeId) {

        int pageSize = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        // 多取一条用来判断还有没有下一页，返回前去掉
        List<DocumentSummary> rows = documents.list(pageSize + 1, beforeId);
        boolean hasMore = rows.size() > pageSize;
        List<DocumentSummary> page = hasMore ? rows.subList(0, pageSize) : rows;

        List<DocumentSummaryResponse> items = page.stream()
                .map(DocumentController::toSummary)
                .toList();

        Long nextCursor = hasMore ? items.getLast().id() : null;
        return new DocumentPageResponse(items, nextCursor, documents.count());
    }

    @GetMapping("/{id}")
    public DocumentResponse get(@PathVariable long id) {
        return toResponse(documents.get(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        documents.delete(id);
    }

    private static DocumentSummaryResponse toSummary(DocumentSummary summary) {
        return new DocumentSummaryResponse(
                summary.id(),
                summary.title(),
                summary.url(),
                summary.createdAt(),
                summary.charCount(),
                summary.chunkCount());
    }

    private static DocumentResponse toResponse(Document document) {
        return new DocumentResponse(
                document.id(),
                document.title(),
                document.url(),
                document.canonicalUrl(),
                document.sourceType(),
                document.lang(),
                document.charCount(),
                document.status(),
                document.createdAt(),
                document.fetchedAt());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
