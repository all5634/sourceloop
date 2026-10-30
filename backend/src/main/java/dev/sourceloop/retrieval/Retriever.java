package dev.sourceloop.retrieval;

import java.util.List;

/**
 * 检索器接口。M2 只有 FTS 实现；向量与混合检索作为后续实验变量接入，
 * 并且必须在运行时可选（请求参数），否则评估对照实验就得改代码重编译。
 */
public interface Retriever {

    String name();

    List<RetrievalHit> search(String query, int topK);
}
