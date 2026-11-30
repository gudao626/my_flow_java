package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.CiDiagnosisRecord;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 通用新增/详情查询交给 BaseMapper，只补充按 Job 筛选的历史分页。 */
public interface CiDiagnosisRecordMapper extends BaseMapper<CiDiagnosisRecord> {
    @Select(
            """
            <script>
            SELECT id, source_url, head_sha, diagnosis_status, created_at, payload
            FROM ci_diagnoses
            <if test="sourceUrl != null">WHERE source_url = #{sourceUrl}</if>
            ORDER BY rowid DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<CiDiagnosisRecord> selectHistory(
            @Param("limit") int limit,
            @Param("offset") int offset,
            @Param("sourceUrl") String sourceUrl);
}
