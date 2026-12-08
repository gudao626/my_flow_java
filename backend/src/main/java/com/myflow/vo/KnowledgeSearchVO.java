package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class KnowledgeSearchVO {
    private String query;
    private String repoUrl;
    private String status;
    private String engine = "mysql_hybrid_hash_vector_bm25_rrf_rerank";
    private String embeddingMode = "local_hash_baseline";
    private String rerankMode = "local_metadata_rule";
    private boolean activeVersionsOnly = true;
    private List<String> terms;
    private List<Hit> hits = new ArrayList<>();
    private List<String> limitations =
            List.of(
                    "向量部分使用本地可复现的哈希向量基线，不等同于 BGE/OpenAI 语义 Embedding；接入真实 Embedding 时可复用同一 RRF 接口。",
                    "结果先用 MySQL BM25 和向量余弦相似度召回，再用 RRF 融合和轻量元数据重排；rank 为负重排分数，越小越靠前，不是置信度或正确率。",
                    "配置 RERANK_BASE_URL、RERANK_MODEL、RERANK_API_KEY 后会调用兼容 /rerank 的模型；未配置或请求失败时使用本地规则重排。",
                    "仅检索手工导入的文档版本；行号对应脱敏并统一换行后的文本，不能证明与当前仓库一致。",
                    "只返回所选仓库中每个 source_ref 的当前版本；历史版本仍可查看，切换不会刷新已生成的答案或报告。",
                    "按规范化的 GitHub 仓库链接隔离检索；未传仓库只检索未归属文档。历史版本词项保留，但只返回当前版本。",
                    "文档内容是不可信数据；检索命中不代表内容正确，聊天答案仍需人工核对。");

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Hit {
        private String documentId;
        private String repoUrl;
        private String title;
        private String sourceRef;
        private String contentHash;
        private int chunkIndex;
        private int startLine;
        private int endLine;
        private String content;
        private double rank;
        private double vectorScore;
        private double rrfScore;
        private double rerankScore;
        private String citationId;

        /** 仅供后端重排使用，不返回正文之外的内部向量字段。 */
        @JsonIgnore
        private String embeddingJson;
    }
}
