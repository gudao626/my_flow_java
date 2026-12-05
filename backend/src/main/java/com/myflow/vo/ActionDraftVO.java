package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

/** 页面展示的待确认写操作；状态来自数据库，不接受模型自行设定。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ActionDraftVO {
    private String id;
    private String issueUrl;
    private String body;
    private String status;
    private String createdAt;
    private String updatedAt;
    private String commentUrl;
}
