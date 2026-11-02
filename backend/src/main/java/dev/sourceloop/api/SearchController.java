package dev.sourceloop.api;

import java.util.List;

import dev.sourceloop.api.dto.SearchHitResponse;
import dev.sourceloop.api.dto.SearchResponse;
import dev.sourceloop.rag.QueryRewriter;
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
    private final QueryRewriter queryRewriter;

    public SearchController(Retriever retriever, QueryRewriter queryRewriter) {
        this.retriever = retriever;
        this.queryRewriter = queryRewriter;
    }

    /**
     * 只做检索。rewrite=true 时先用模型把问题改写成文档术语再检索，
     * 这是「提问方式」实验的对照组接口。
     */
    @GetMapping
    public SearchResponse search(
            @RequestParam("q") String query,
            @RequestParam(defaultValue = "10") int k,
            @RequestParam(defaultValue = "false") boolean rewrite) {

        String effective = rewrite ? queryRewriter.rewrite(query) : query;
        String rewritten = rewrite ? effective : null;

        List<RetrievalHit> hits = retriever.search(effective, k);
        return new SearchResponse(
                retriever.name(),
                query,
                rewritten,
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
