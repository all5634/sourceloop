package dev.sourceloop.api;

import dev.sourceloop.api.dto.HealthResponse;
import dev.sourceloop.document.DocumentService;
import dev.sourceloop.document.TextChunker;
import dev.sourceloop.rag.LlmClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final DocumentService documents;
    private final LlmClient llmClient;
    private final TextChunker chunker;

    public HealthController(DocumentService documents, LlmClient llmClient, TextChunker chunker) {
        this.documents = documents;
        this.llmClient = llmClient;
        this.chunker = chunker;
    }

    @GetMapping
    public HealthResponse health() {
        return new HealthResponse(
                "ok",
                documents.count(),
                "0.1.0",
                llmClient.name(),
                chunker.targetSize(),
                chunker.maxSize());
    }
}
