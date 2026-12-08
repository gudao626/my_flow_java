package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.WeeklyReportRecord;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

public interface WeeklyReportMapper extends BaseMapper<WeeklyReportRecord> {
    @Select(
            "SELECT id,repo_url,week_start,created_at,status,payload,knowledge_document_id FROM"
                + " weekly_reports ORDER BY seq DESC LIMIT #{limit} OFFSET #{offset}")
    List<WeeklyReportRecord> selectHistory(@Param("limit") int limit, @Param("offset") int offset);

    @Update(
            "UPDATE weekly_reports SET status='published',knowledge_document_id=#{documentId} WHERE"
                + " id=#{id} AND knowledge_document_id IS NULL")
    int markPublished(@Param("id") String id, @Param("documentId") String documentId);

    // 五类已有报告统一按来源和生成时间过滤；只取有限条，避免一份周报耗尽模型窗口。
    @Select(
            """
SELECT kind,id,source_url,created_at,payload FROM (
 SELECT 'workflow' kind,id,source_url,created_at,payload FROM workflow_runs
 UNION ALL SELECT 'review',id,source_url,JSON_UNQUOTE(JSON_EXTRACT(payload,'$.created_at')),payload FROM reviews
 UNION ALL SELECT 'issue',id,source_url,created_at,payload FROM issue_triages
 UNION ALL SELECT 'ci',id,source_url,created_at,payload FROM ci_diagnoses
 UNION ALL SELECT 'health',id,source_url,created_at,payload FROM repo_health_snapshots
) evidence WHERE (lower(source_url)=lower(#{repoUrl}) OR substr(lower(source_url),1,length(#{prefix}))=lower(#{prefix}))
  AND created_at >= #{start} AND created_at < #{end}
ORDER BY created_at DESC LIMIT 30
""")
    List<Map<String, Object>> selectEvidence(
            @Param("repoUrl") String repoUrl,
            @Param("prefix") String prefix,
            @Param("start") String start,
            @Param("end") String end);
}
