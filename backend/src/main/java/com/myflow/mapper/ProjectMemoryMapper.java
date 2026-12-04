package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.ProjectMemory;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

public interface ProjectMemoryMapper extends BaseMapper<ProjectMemory> {
    @Update(
            "UPDATE project_memories SET status='approved',decided_at=#{at} WHERE id=#{id} AND"
                + " status='pending'")
    int approve(@Param("id") String id, @Param("at") String at);

    @Update(
            "UPDATE project_memories SET status='revoked',decided_at=#{at} WHERE id=#{id} AND"
                + " status='approved'")
    int revoke(@Param("id") String id, @Param("at") String at);

    @Insert("""
            <script>
            INSERT INTO project_memory_terms(term,memory_id,frequency) VALUES
            <foreach collection="counts" index="term" item="freq" separator=",">
              (#{term},#{id},#{freq})
            </foreach>
            </script>
            """)
    int index(@Param("id") String id, @Param("counts") Map<String,Integer> counts);

    @Delete("DELETE FROM project_memory_terms WHERE memory_id=#{id}")
    int removeIndex(@Param("id") String id);

    @Select(
            "SELECT id,repo_url,content,source_ref,status,created_at,decided_at FROM"
                + " project_memories ORDER BY seq DESC LIMIT #{limit} OFFSET #{offset}")
    List<ProjectMemory> selectHistory(@Param("limit") int limit, @Param("offset") int offset);

    @Select(
            """
<script>
SELECT m.id,m.repo_url,m.content,m.source_ref,m.status,m.created_at,m.decided_at
FROM (SELECT memory_id,SUM(frequency) AS score FROM project_memory_terms
      WHERE term IN <foreach collection="terms" item="term" open="(" separator="," close=")">#{term}</foreach>
      GROUP BY memory_id) matched
JOIN project_memories m ON m.id=matched.memory_id
WHERE m.repo_url=#{repoUrl} AND m.status='approved'
ORDER BY matched.score DESC,m.id LIMIT #{limit}
</script>
""")
    List<ProjectMemory> search(
            @Param("repoUrl") String repoUrl,
            @Param("terms") List<String> terms,
            @Param("limit") int limit);
}
