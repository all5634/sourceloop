package dev.sourceloop.api;

import java.util.List;

import dev.sourceloop.api.dto.SearchHitResponse;
import dev.sourceloop.api.dto.SearchResponse;
import dev.sourceloop.retrieval.RetrievalHit;
import dev.sourceloop.retrieval.Retriever;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/search")
public class SearchController {

    private final Retriever retriever;

    public SearchController(Retriever retriever) {
        this.retriever = retriever;
    }

    /**
     * 只做检索，不调用模型。这条接口是评估实验的入口：
     * 换检索方法时改的是 retriever 实现，接口形状不变。
     */
    @GetMapping
    public SearchResponse search(
            @RequestParam("q") String query,
            @RequestParam(defaultValue = "10") int k) {

        List<RetrievalHit> hits = retriever.search(query, k);
        return new SearchResponse(
                retriever.name(),
                query,
                hits.stream().map(SearchController::toResponse).toList());
    }

    private static SearchHitResponse toResponse(RetrievalHit hit) {
        return new SearchHitResponse(
                hit.chunkId(),
                hit.documentId(),
                hit.title(),
                hit.url(),
                hit.content(),
                hit.startOffset(),
                hit.endOffset(),
                hit.rank(),
                hit.score(),
                hit.scoreKind());
    }
}
