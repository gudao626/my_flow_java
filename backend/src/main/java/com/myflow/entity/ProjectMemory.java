package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("project_memories")
public class ProjectMemory {
    @TableId(type = IdType.INPUT)
    private String id;

    private String repoUrl;
    private String content;
    private String sourceRef;
    private String status;
    private String createdAt;
    private String decidedAt;
}
