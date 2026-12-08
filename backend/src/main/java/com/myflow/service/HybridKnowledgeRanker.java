package com.myflow.service;

import com.myflow.utils.KnowledgeEmbedding;
import com.myflow.vo.KnowledgeSearchVO;
import com.myflow.llm.EmbeddingService;
import com.myflow.llm.RerankService;

import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 关键词 BM25 + 向量候选 + RRF 融合 + 规则重排。
 * RRF 不直接比较 BM25 与余弦分数的量纲，避免两种分数不能相加的问题。
 */
@Component
public class HybridKnowledgeRanker {
    private static final int RRF_K = 60;
    private static final int MAX_VECTOR_CANDIDATES = 50;
    private static final double VECTOR_MIN_SCORE = 0.20;
    private final EmbeddingService embeddings;
    private final RerankService reranker;

    @Autowired
    public HybridKnowledgeRanker(EmbeddingService embeddings, RerankService reranker) {
        this.embeddings = embeddings;
        this.reranker = reranker;
    }

    /** 纯内存练习使用本地向量，不需要启动 Spring。 */
    public HybridKnowledgeRanker() {
        this.embeddings = null;
        this.reranker = null;
    }

    public List<KnowledgeSearchVO.Hit> rank(
            String query,
            List<String> terms,
            List<KnowledgeSearchVO.Hit> lexicalHits,
            List<KnowledgeSearchVO.Hit> allActiveChunks,
            int limit) {
        var lexicalRanks = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < lexicalHits.size(); i++)
            lexicalRanks.put(key(lexicalHits.get(i)), i + 1);

        double[] queryVector = embeddings == null ? KnowledgeEmbedding.encode(query) : embeddings.embed(query);
        var vectorHits = allActiveChunks.stream()
                .map(hit -> new Scored(hit, KnowledgeEmbedding.cosine(queryVector, vector(hit))))
                .filter(item -> lexicalRanks.containsKey(key(item.hit()))
                        || item.score() >= VECTOR_MIN_SCORE)
                .sorted(Comparator.comparingDouble(Scored::score).reversed())
                .limit(MAX_VECTOR_CANDIDATES)
                .toList();
        var vectorRanks = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < vectorHits.size(); i++) vectorRanks.put(key(vectorHits.get(i).hit()), i + 1);

        var candidates = new LinkedHashMap<String, KnowledgeSearchVO.Hit>();
        lexicalHits.forEach(hit -> candidates.put(key(hit), hit));
        vectorHits.forEach(item -> candidates.putIfAbsent(key(item.hit()), item.hit()));

        var queryTerms = terms.stream().map(String::toLowerCase).collect(Collectors.toSet());
        var scored = candidates.values().stream()
                .map(hit -> score(hit, lexicalRanks.get(key(hit)), vectorRanks.get(key(hit)),
                        KnowledgeEmbedding.cosine(queryVector, vector(hit)), queryTerms))
                .toList();
        var modelScores = reranker == null ? Map.<String, Double>of() : reranker.rerank(query, scored);
        scored.forEach(hit -> {
            Double modelScore = modelScores.get(key(hit));
            if (modelScore != null) {
                hit.setRerankScore(modelScore);
                hit.setRank(-modelScore);
            }
        });
        return scored.stream()
                .sorted(Comparator.comparingDouble(KnowledgeSearchVO.Hit::getRerankScore).reversed())
                .limit(limit).toList();
    }

    private KnowledgeSearchVO.Hit score(
            KnowledgeSearchVO.Hit hit,
            Integer lexicalRank,
            Integer vectorRank,
            double vectorScore,
            Set<String> queryTerms) {
        double rrf = (lexicalRank == null ? 0 : 1.0 / (RRF_K + lexicalRank))
                + (vectorRank == null ? 0 : 1.0 / (RRF_K + vectorRank));
        String metadata = ((hit.getTitle() == null ? "" : hit.getTitle()) + " "
                + (hit.getSourceRef() == null ? "" : hit.getSourceRef())).toLowerCase();
        long metadataMatches = queryTerms.stream().filter(metadata::contains).count();
        // 少量元数据 boost 只用于同分时稳定排序，不能压过证据正文的召回结果。
        double rerank = rrf + vectorScore * 0.05 + metadataMatches * 0.002;
        hit.setVectorScore(vectorScore);
        hit.setRrfScore(rrf);
        hit.setRerankScore(rerank);
        hit.setRank(-rerank);
        return hit;
    }

    private double[] vector(KnowledgeSearchVO.Hit hit) {
        double[] stored = KnowledgeEmbedding.parse(hit.getEmbeddingJson());
        boolean hasStoredValue = Arrays.stream(stored).anyMatch(value -> value != 0);
        return hasStoredValue ? stored : KnowledgeEmbedding.encode(hit.getContent());
    }

    private String key(KnowledgeSearchVO.Hit hit) {
        return hit.getDocumentId() + ":" + hit.getChunkIndex();
    }

    private record Scored(KnowledgeSearchVO.Hit hit, double score) {}
}
