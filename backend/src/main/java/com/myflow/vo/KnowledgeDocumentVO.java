package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

/** 列表只返回元数据；正文通过独立详情接口按需读取。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class KnowledgeDocumentVO {
    private String documentId;
    private String title;
    private String repoUrl;
    private String sourceRef;
    private String contentHash;
    private String createdAt;
    private int chunkCount;
    private boolean alreadyExists;
    private boolean active;
    // 仅导入响应和详情返回正文；分页列表中为 null。
    private String content;
}
