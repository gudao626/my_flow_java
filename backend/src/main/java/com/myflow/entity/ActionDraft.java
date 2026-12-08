package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("action_drafts")
public class ActionDraft {
    @TableId(type = IdType.INPUT)
    private String id;

    private String issueUrl;
    private String body;
    private String status;
    private String createdAt;
    private String updatedAt;
    private String commentUrl;
}
