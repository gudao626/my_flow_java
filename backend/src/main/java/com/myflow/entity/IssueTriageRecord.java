package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/** 只把检索字段单独存列，完整分诊报告序列化到 payload。 */
@Data
@TableName("issue_triages")
public class IssueTriageRecord {
    @TableId(type = IdType.INPUT)
    private String id;

    private String sourceUrl;
    private String triageStatus;
    private String issueUpdatedAt;
    private String createdAt;
    private String payload;
}
