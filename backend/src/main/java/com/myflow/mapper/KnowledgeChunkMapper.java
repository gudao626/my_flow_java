package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.KnowledgeDocument;
import com.myflow.vo.KnowledgeSearchVO;

import org.apache.ibatis.annotations.*;

import java.util.List;

public interface KnowledgeChunkMapper extends BaseMapper<KnowledgeDocument.Chunk> {
    @Insert("INSERT INTO knowledge_fts(chunk_id,search_terms) VALUES(#{chunkId},#{terms})")
    int insertIndex(@Param("chunkId") String chunkId, @Param("terms") String terms);

    @Select(
            """
            SELECT d.id AS document_id,d.title,d.source_ref,d.content_hash,
                   c.chunk_index,c.start_line,c.end_line,c.content,bm25(knowledge_fts) AS rank
            FROM knowledge_fts
            JOIN knowledge_chunks c ON c.id=knowledge_fts.chunk_id
            JOIN knowledge_documents d ON d.id=c.document_id
            JOIN knowledge_sources s ON s.source_ref=d.source_ref AND s.active_document_id=d.id
            WHERE knowledge_fts MATCH #{expression}
            ORDER BY rank,c.id LIMIT #{limit}
            """)
    List<KnowledgeSearchVO.Hit> search(
            @Param("expression") String expression, @Param("limit") int limit);
}
