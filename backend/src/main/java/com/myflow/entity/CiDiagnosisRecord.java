package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/** 一次 CI 诊断的数据库记录；只保存脱敏后的报告，不保存原始日志或临时下载地址。 */
@Data
@TableName("ci_diagnoses")
public class CiDiagnosisRecord {
    @TableId(type = IdType.INPUT)
    private String id;

    // 常用检索字段单独存列；报告的完整结构放在 payload 中。
    private String sourceUrl;
    private String headSha;
    private String diagnosisStatus;
    private String createdAt;
    private String payload;
}
