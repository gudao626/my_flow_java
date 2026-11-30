package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.IssueTriageRecord;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface IssueTriageRecordMapper extends BaseMapper<IssueTriageRecord> {
    @Select(
            """
            <script>
            SELECT id, source_url, triage_status, issue_updated_at, created_at, payload
            FROM issue_triages
            <if test="sourceUrl != null">WHERE source_url = #{sourceUrl}</if>
            ORDER BY rowid DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<IssueTriageRecord> selectHistory(
            @Param("limit") int limit,
            @Param("offset") int offset,
            @Param("sourceUrl") String sourceUrl);
}
