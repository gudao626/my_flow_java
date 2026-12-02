package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("repo_health_snapshots")
public class RepoHealthRecord {
    @TableId(type = IdType.INPUT)
    private String id;

    private String sourceUrl;
    private String status;
    private String createdAt;
    private String payload;
}
