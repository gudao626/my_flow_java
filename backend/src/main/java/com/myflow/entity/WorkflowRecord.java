package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.*;

import lombok.Data;

@Data
@TableName("workflow_runs")
public class WorkflowRecord {
    @TableId(type = IdType.INPUT)
    private String id;

    private String sourceUrl;
    private String status;
    private String createdAt;
    private String payload;
}
