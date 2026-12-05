package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class KnowledgeSearchVO {
    private String query;
    private String repoUrl;
    private String status;
    private String engine = "mysql_term_bm25";
    private boolean activeVersionsOnly = true;
    private List<String> terms;
    private List<Hit> hits = new ArrayList<>();
    private List<String> limitations =
            List.of(
                    "这是关键词全文检索，尚未接入 Embedding、向量检索或重排模型。",
                    "结果按当前版本片段上的 BM25 排序；rank 为负 BM25，越小越靠前，不是置信度或正确率。",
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
        private String citationId;
    }
}
