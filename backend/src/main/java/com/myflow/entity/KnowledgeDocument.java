package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;

/** 文档及其片段是两张表；子实体放在父文件内，不再拆出一套重复数据类。 */
@Data
@TableName("knowledge_documents")
public class KnowledgeDocument {
    @TableId(type = IdType.INPUT)
    private String id;

    private String title;
    private String repoUrl;
    private String sourceRef;
    private String contentHash;
    private String content;
    private String createdAt;
    private int chunkCount;

    // 查询时由当前版本指针计算，不是 knowledge_documents 中的实际列。
    @TableField(exist = false)
    private boolean active;

    @Data
    @TableName("knowledge_chunks")
    public static class Chunk {
        @TableId(type = IdType.INPUT)
        private String id;

        private String documentId;
        private int chunkIndex;
        private int startLine;
        private int endLine;
        private String content;

        /** 轻量向量序列化结果；旧数据为空时检索阶段会按正文懒计算。 */
        private String embeddingJson;
    }
}
