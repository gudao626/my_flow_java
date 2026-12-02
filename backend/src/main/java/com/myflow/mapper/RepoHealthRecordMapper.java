package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.RepoHealthRecord;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface RepoHealthRecordMapper extends BaseMapper<RepoHealthRecord> {
    @Select(
            "SELECT id,source_url,status,created_at,payload FROM repo_health_snapshots ORDER BY"
                + " rowid DESC LIMIT #{limit} OFFSET #{offset}")
    List<RepoHealthRecord> selectHistory(@Param("limit") int limit, @Param("offset") int offset);
}
