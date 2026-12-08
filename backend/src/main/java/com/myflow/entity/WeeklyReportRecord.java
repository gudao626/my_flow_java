package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;

@Data
@TableName("weekly_reports")
public class WeeklyReportRecord {
    @TableId(type = IdType.INPUT)
    private String id;

    private String repoUrl;
    private String weekStart;
    private String createdAt;
    private String status;
    private String payload;
    private String knowledgeDocumentId;
}
