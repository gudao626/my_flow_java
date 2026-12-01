package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.WorkflowRecord;

import org.apache.ibatis.annotations.*;

import java.util.List;

public interface WorkflowRecordMapper extends BaseMapper<WorkflowRecord> {
    @Select(
            "SELECT id,source_url,status,created_at,payload FROM workflow_runs ORDER BY rowid DESC"
                + " LIMIT #{limit} OFFSET #{offset}")
    List<WorkflowRecord> selectHistory(@Param("limit") int limit, @Param("offset") int offset);
}
