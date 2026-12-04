package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.KnowledgeDocument;
import com.myflow.vo.KnowledgeSearchVO;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Map;

public interface KnowledgeChunkMapper extends BaseMapper<KnowledgeDocument.Chunk> {
    @Insert("""
            <script>
            INSERT INTO knowledge_terms(term,chunk_id,frequency) VALUES
            <foreach collection="counts" index="term" item="freq" separator=",">
              (#{term},#{chunkId},#{freq})
            </foreach>
            </script>
            """)
    int insertIndex(@Param("chunkId") String chunkId, @Param("counts") Map<String,Integer> counts);

    @Select(
            """
            <script>
            SELECT d.id AS document_id,d.title,d.source_ref,d.content_hash,
                   c.chunk_index,c.start_line,c.end_line,c.content,
                   1.0/(1.0+matched.score) AS `rank`
            FROM (SELECT chunk_id,SUM(frequency) AS score FROM knowledge_terms
                  WHERE term IN <foreach collection="terms" item="term" open="(" separator="," close=")">#{term}</foreach>
                  GROUP BY chunk_id) matched
            JOIN knowledge_chunks c ON c.id=matched.chunk_id
            JOIN knowledge_documents d ON d.id=c.document_id
            JOIN knowledge_sources s ON s.source_ref=d.source_ref AND s.active_document_id=d.id
            ORDER BY matched.score DESC,c.id LIMIT #{limit}
            </script>
            """)
    List<KnowledgeSearchVO.Hit> search(
            @Param("terms") List<String> terms, @Param("limit") int limit);
}
