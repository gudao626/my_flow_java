package com.myflow;

import com.myflow.service.HybridKnowledgeRanker;
import com.myflow.utils.KnowledgeEmbedding;
import com.myflow.vo.KnowledgeSearchVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** RRF 与重排的纯内存验证，不访问数据库、模型或 GitHub。 */
class HybridKnowledgeRankerTest {
    private KnowledgeSearchVO.Hit hit(String id, String content) {
        var hit = new KnowledgeSearchVO.Hit();
        hit.setDocumentId(id);
        hit.setChunkIndex(1);
        hit.setTitle(id);
        hit.setSourceRef("docs/" + id + ".md");
        hit.setContent(content);
        hit.setEmbeddingJson(KnowledgeEmbedding.serialize(KnowledgeEmbedding.encode(content)));
        return hit;
    }

    @Test
    void lexicalAndVectorSignalsProduceExplainableScores() {
        var alpha = hit("alpha", "alpha deploy backend");
        var beta = hit("beta", "beta unrelated");
        var result = new HybridKnowledgeRanker().rank(
                "alpha deploy", List.of("alpha", "deploy"), List.of(alpha), List.of(alpha, beta), 2);
        assertEquals("alpha", result.get(0).getDocumentId());
        assertTrue(result.get(0).getVectorScore() > 0);
        assertTrue(result.get(0).getRrfScore() > 0);
        assertTrue(result.get(0).getRerankScore() > 0);
        assertTrue(result.get(0).getRank() < 0);
    }

    @Test
    void lexicalCandidateIsKeptEvenWhenStoredVectorIsMissing() {
        var hit = hit("legacy", "legacy backend");
        hit.setEmbeddingJson(null);
        var result = new HybridKnowledgeRanker().rank(
                "legacy", List.of("legacy"), List.of(hit), List.of(hit), 1);
        assertEquals(1, result.size());
        assertEquals("legacy", result.get(0).getDocumentId());
    }
}
