package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.ProjectMemory;

import org.apache.ibatis.annotations.*;

import java.util.List;

public interface ProjectMemoryMapper extends BaseMapper<ProjectMemory> {
    @Update(
            "UPDATE project_memories SET status='approved',decided_at=#{at} WHERE id=#{id} AND"
                + " status='pending'")
    int approve(@Param("id") String id, @Param("at") String at);

    @Update(
            "UPDATE project_memories SET status='revoked',decided_at=#{at} WHERE id=#{id} AND"
                + " status='approved'")
    int revoke(@Param("id") String id, @Param("at") String at);

    @Insert("INSERT INTO project_memory_fts(memory_id,search_terms) VALUES(#{id},#{terms})")
    int index(@Param("id") String id, @Param("terms") String terms);

    @Delete("DELETE FROM project_memory_fts WHERE memory_id=#{id}")
    int removeIndex(@Param("id") String id);

    @Select(
            "SELECT id,repo_url,content,source_ref,status,created_at,decided_at FROM"
                + " project_memories ORDER BY rowid DESC LIMIT #{limit} OFFSET #{offset}")
    List<ProjectMemory> selectHistory(@Param("limit") int limit, @Param("offset") int offset);

    @Select(
            """
SELECT m.id,m.repo_url,m.content,m.source_ref,m.status,m.created_at,m.decided_at
FROM project_memory_fts JOIN project_memories m ON m.id=project_memory_fts.memory_id
WHERE project_memory_fts MATCH #{expression} AND m.repo_url=#{repoUrl} AND m.status='approved'
ORDER BY bm25(project_memory_fts) LIMIT #{limit}
""")
    List<ProjectMemory> search(
            @Param("repoUrl") String repoUrl,
            @Param("expression") String expression,
            @Param("limit") int limit);
}
