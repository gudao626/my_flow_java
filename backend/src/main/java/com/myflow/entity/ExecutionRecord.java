package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/** 数据库实体，与原 executions 表兼容；payload 是完整业务对象的 JSON。 */
@Data
@TableName("executions")
public class ExecutionRecord {
    @TableId(type = IdType.INPUT)
    private String id;

    private String sourceUrl;
    private String finishReason;
    private String payload;
}
