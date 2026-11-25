package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.ExecutionRecord;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** BaseMapper 提供 insert/selectById；这里仅补充按写入顺序的 offset 分页。 */
public interface ExecutionRecordMapper extends BaseMapper<ExecutionRecord> {
    @Select(
            """
            <script>
            SELECT id, source_url, finish_reason, payload FROM executions
            <if test="finishReason != null">WHERE finish_reason = #{finishReason}</if>
            ORDER BY rowid DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ExecutionRecord> selectHistory(
            @Param("limit") int limit,
            @Param("offset") int offset,
            @Param("finishReason") String finishReason);
}
