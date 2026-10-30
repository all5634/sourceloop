package dev.sourceloop.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import dev.sourceloop.persistence.ChatRepository;
import dev.sourceloop.persistence.EvidenceRepository;
import dev.sourceloop.retrieval.RetrievalHit;
import dev.sourceloop.retrieval.Retriever;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 问答编排：检索 → 组装提示词 → 调模型 → 解析 → 核验引用 → 落库。
 *
 * 关键约束：模型调用必须在事务之外。连接池只有 1 个连接，如果把 LLM 的
 * 几秒到几十秒延迟包在事务里，整个服务在这段时间内无法响应任何请求。
 */
@Service
public class ChatService {

    private static final int DEFAULT_TOP_K = 8;
    private static final int MAX_TOP_K = 20;
    private static final int TITLE_MAX_LENGTH = 60;

    private static final String REFUSAL_TEXT = "资料库里没有找到足够证据回答这个问题。";
    private static final String INSUFFICIENT_TEXT = "检索到的资料不足以支持结论，这里不作回答。";

    private final ChatRepository chatRepository;
    private final EvidenceRepository evidenceRepository;
    private final Retriever retriever;
    private final PromptBuilder promptBuilder;
    private final LlmClient llmClient;
    private final AnswerParser answerParser;
    private final CitationVerifier citationVerifier;
    private final TransactionTemplate transactionTemplate;

    public ChatService(
            ChatRepository chatRepository,
            EvidenceRepository evidenceRepository,
            Retriever retriever,
            PromptBuilder promptBuilder,
            LlmClient llmClient,
            AnswerParser answerParser,
            CitationVerifier citationVerifier,
            TransactionTemplate transactionTemplate) {
        this.chatRepository = chatRepository;
        this.evidenceRepository = evidenceRepository;
        this.retriever = retriever;
        this.promptBuilder = promptBuilder;
        this.llmClient = llmClient;
        this.answerParser = answerParser;
        this.citationVerifier = citationVerifier;
        this.transactionTemplate = transactionTemplate;
    }

    public ChatResult answer(String question, Long conversationId, Integer topK) {
        String asked = question.strip();
        int k = Math.min(Math.max(topK == null ? DEFAULT_TOP_K : topK, 1), MAX_TOP_K);

        long conversation = conversationId != null
                ? conversationId
                : chatRepository.createConversation(conversationTitle(asked));
        long userMessageId = chatRepository.insertMessage(conversation, "user", asked);

        List<RetrievalHit> hits = retriever.search(asked, k);

        // 没有命中就不调模型：让模型在空上下文上发挥，只会得到编造的回答。
        if (hits.isEmpty()) {
            return persist(conversation, userMessageId, REFUSAL_TEXT,
                    llmClient.name(), PromptBuilder.PROMPT_VERSION, retriever.name(), k,
                    null, null, 0L, true, List.of(), List.of());
        }

        List<ContextChunk> contexts = hits.stream()
                .map(hit -> new ContextChunk(hit.chunkId(), hit.documentId(), hit.title(), hit.url(), hit.content()))
                .toList();

        PromptBuilder.Prompt prompt = promptBuilder.build(asked, contexts);

        long startedAt = System.nanoTime();
        LlmClient.LlmCompletion completion = llmClient.complete(
                new LlmRequest(prompt.system(), prompt.user(), contexts));
        long latencyMs = (System.nanoTime() - startedAt) / 1_000_000;

        AnswerParser.ParsedAnswer parsed = answerParser.parse(completion.text());
        Map<Long, RetrievalHit> hitsById = hits.stream()
                .collect(Collectors.toMap(RetrievalHit::chunkId, hit -> hit, (first, second) -> first));

        List<ChatResult.Claim> claims = verifyClaims(parsed.claims(), hitsById);
        boolean refused = parsed.insufficientEvidence() || claims.isEmpty();

        String answerText = refused
                ? (claims.isEmpty() ? INSUFFICIENT_TEXT : REFUSAL_TEXT)
                : claims.stream()
                        .map(ChatResult.Claim::text)
                        .filter(text -> text != null && !text.isBlank())
                        .collect(Collectors.joining("\n"));

        return persist(conversation, userMessageId, answerText, llmClient.name(), prompt.version(),
                retriever.name(), k, completion.tokensIn(), completion.tokensOut(), latencyMs,
                refused, claims, hits);
    }

    private List<ChatResult.Claim> verifyClaims(
            List<AnswerParser.ParsedClaim> parsedClaims,
            Map<Long, RetrievalHit> hitsById) {

        List<ChatResult.Claim> claims = new ArrayList<>();

        for (int index = 0; index < parsedClaims.size(); index++) {
            AnswerParser.ParsedClaim parsed = parsedClaims.get(index);
            List<ChatResult.Citation> citations = new ArrayList<>();
            boolean supported = false;

            for (AnswerParser.ParsedCitation cited : parsed.citations()) {
                if (cited.chunkId() == null) {
                    continue;
                }

                RetrievalHit hit = hitsById.get(cited.chunkId());
                if (hit == null) {
                    // 模型引用了不在上下文里的片段：不写库（外键会失败），但在响应里留痕
                    citations.add(new ChatResult.Citation(cited.chunkId(), 0L, null, null,
                            cited.quote(), false, "chunk_not_in_context", null, 0, 0));
                    continue;
                }

                CitationVerifier.Verification verification = citationVerifier.verify(cited.quote(), hit.content());
                if (verification.verified()) {
                    supported = true;
                }

                citations.add(new ChatResult.Citation(
                        hit.chunkId(), hit.documentId(), hit.title(), hit.url(),
                        cited.quote(), verification.verified(), verification.note(),
                        hit.content(), hit.startOffset(), hit.endOffset()));
            }

            claims.add(new ChatResult.Claim(index, parsed.text() == null ? "" : parsed.text(), supported, citations));
        }

        return claims;
    }

    private ChatResult persist(
            long conversationId,
            long userMessageId,
            String answerText,
            String model,
            String promptVersion,
            String retrieverName,
            int topK,
            Integer tokensIn,
            Integer tokensOut,
            long latencyMs,
            boolean refused,
            List<ChatResult.Claim> claims,
            List<RetrievalHit> hits) {

        ChatResult result = transactionTemplate.execute(status -> {
            long assistantMessageId = chatRepository.insertMessage(conversationId, "assistant", answerText);
            long answerId = chatRepository.insertAnswer(assistantMessageId, model, promptVersion,
                    retrieverName, topK, tokensIn, tokensOut, latencyMs, refused);

            chatRepository.insertRetrievalRecords(answerId, retrieverName, hits);

            for (ChatResult.Claim claim : claims) {
                long claimId = evidenceRepository.insertClaim(answerId, claim.index(), claim.text(), claim.supported());
                for (ChatResult.Citation citation : claim.citations()) {
                    if (citation.chunkId() <= 0) {
                        continue;
                    }
                    evidenceRepository.insertCitation(claimId, citation.chunkId(),
                            citation.quote() == null ? "" : citation.quote(),
                            citation.verified(), "substring", citation.note());
                }
            }

            return new ChatResult(conversationId, userMessageId, answerId, refused, answerText,
                    model, promptVersion, retrieverName, topK, latencyMs, tokensIn, tokensOut, claims, hits);
        });

        return Objects.requireNonNull(result, "事务没有返回结果");
    }

    private static String conversationTitle(String question) {
        String flat = question.replaceAll("\\s+", " ").strip();
        return flat.length() <= TITLE_MAX_LENGTH ? flat : flat.substring(0, TITLE_MAX_LENGTH) + "…";
    }
}
