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
            WITH active_chunks AS (
              SELECT c.id FROM knowledge_chunks c
              JOIN knowledge_documents d ON d.id=c.document_id
              JOIN knowledge_sources s ON s.repo_url=d.repo_url AND s.source_ref=d.source_ref
                AND s.active_document_id=d.id
              WHERE d.repo_url=#{repoUrl}
            ), lengths AS (
              SELECT ac.id AS chunk_id,COALESCE(SUM(t.frequency),0) AS dl
              FROM active_chunks ac LEFT JOIN knowledge_terms t ON t.chunk_id=ac.id
              GROUP BY ac.id
            ), corpus AS (
              SELECT COUNT(*) AS n,AVG(dl) AS avgdl FROM lengths
            ), term_df AS (
              SELECT t.term,COUNT(*) AS df FROM knowledge_terms t
              JOIN active_chunks ac ON ac.id=t.chunk_id
              WHERE t.term IN <foreach collection="terms" item="term" open="(" separator="," close=")">#{term}</foreach>
              GROUP BY t.term
            ), scored AS (
              SELECT t.chunk_id,
                SUM(LOG(1.0+(corpus.n-term_df.df+0.5)/(term_df.df+0.5))
                  * (t.frequency*2.2)/(t.frequency+1.2*(0.25+0.75*l.dl/NULLIF(corpus.avgdl,0)))) AS score
              FROM knowledge_terms t
              JOIN active_chunks ac ON ac.id=t.chunk_id
              JOIN term_df ON term_df.term=t.term
              JOIN lengths l ON l.chunk_id=t.chunk_id
              CROSS JOIN corpus GROUP BY t.chunk_id
            )
            SELECT d.id AS document_id,d.title,d.repo_url,d.source_ref,d.content_hash,
                   c.chunk_index,c.start_line,c.end_line,c.content,c.embedding_json,
                   -matched.score AS `rank`
            FROM scored matched
            JOIN knowledge_chunks c ON c.id=matched.chunk_id
            JOIN knowledge_documents d ON d.id=c.document_id
            JOIN knowledge_sources s ON s.repo_url=d.repo_url AND s.source_ref=d.source_ref
              AND s.active_document_id=d.id
            ORDER BY matched.score DESC,c.id LIMIT #{limit}
            </script>
            """)
    List<KnowledgeSearchVO.Hit> search(
            @Param("repoUrl") String repoUrl,
            @Param("terms") List<String> terms, @Param("limit") int limit);

    /** 只读取当前版本候选片段；向量相似度和 RRF 在 Java 中计算，避免把向量逻辑写死在 SQL。 */
    @Select("""
            SELECT d.id AS document_id,d.title,d.repo_url,d.source_ref,d.content_hash,
                   c.chunk_index,c.start_line,c.end_line,c.content,c.embedding_json
            FROM knowledge_chunks c
            JOIN knowledge_documents d ON d.id=c.document_id
            JOIN knowledge_sources s ON s.repo_url=d.repo_url AND s.source_ref=d.source_ref
              AND s.active_document_id=d.id
            WHERE d.repo_url=#{repoUrl}
            ORDER BY c.id
            LIMIT #{limit}
            """)
    List<KnowledgeSearchVO.Hit> selectActiveChunks(
            @Param("repoUrl") String repoUrl, @Param("limit") int limit);
}
