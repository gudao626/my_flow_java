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
WITH active_memories AS (
  SELECT id FROM project_memories WHERE repo_url=#{repoUrl} AND status='approved'
), lengths AS (
  SELECT am.id AS memory_id,COALESCE(SUM(t.frequency),0) AS dl
  FROM active_memories am LEFT JOIN project_memory_terms t ON t.memory_id=am.id
  GROUP BY am.id
), corpus AS (
  SELECT COUNT(*) AS n,AVG(dl) AS avgdl FROM lengths
), term_df AS (
  SELECT t.term,COUNT(*) AS df FROM project_memory_terms t
  JOIN active_memories am ON am.id=t.memory_id
  WHERE t.term IN <foreach collection="terms" item="term" open="(" separator="," close=")">#{term}</foreach>
  GROUP BY t.term
), scored AS (
  SELECT t.memory_id,
    SUM(LOG(1.0+(corpus.n-term_df.df+0.5)/(term_df.df+0.5))
      * (t.frequency*2.2)/(t.frequency+1.2*(0.25+0.75*l.dl/NULLIF(corpus.avgdl,0)))) AS score
  FROM project_memory_terms t
  JOIN active_memories am ON am.id=t.memory_id
  JOIN term_df ON term_df.term=t.term
  JOIN lengths l ON l.memory_id=t.memory_id
  CROSS JOIN corpus GROUP BY t.memory_id
)
SELECT m.id,m.repo_url,m.content,m.source_ref,m.status,m.created_at,m.decided_at
FROM scored matched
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
