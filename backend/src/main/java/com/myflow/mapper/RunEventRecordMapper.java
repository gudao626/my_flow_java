package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.RunEventRecord;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface RunEventRecordMapper extends BaseMapper<RunEventRecord> {
    @Select("SELECT * FROM run_events WHERE agent_run_id=#{agentRunId} AND seq>#{afterSeq} ORDER BY seq LIMIT 1000")
    List<RunEventRecord> selectAfter(@Param("agentRunId") String agentRunId, @Param("afterSeq") long afterSeq);
}
