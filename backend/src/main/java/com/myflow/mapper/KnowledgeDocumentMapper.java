package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.KnowledgeDocument;

import org.apache.ibatis.annotations.*;

import java.util.List;

public interface KnowledgeDocumentMapper extends BaseMapper<KnowledgeDocument> {
    @Insert(
            """
INSERT OR IGNORE INTO knowledge_documents
(id,title,source_ref,content_hash,content,created_at,chunk_count)
VALUES(#{id},#{title},#{sourceRef},#{contentHash},#{content},#{createdAt},#{chunkCount})
""")
    int insertIfAbsent(KnowledgeDocument document);

    @Select(
            """
            SELECT d.id,d.title,d.source_ref,d.content_hash,d.created_at,d.chunk_count,
                   CASE WHEN s.active_document_id=d.id THEN 1 ELSE 0 END AS active
            FROM knowledge_documents d LEFT JOIN knowledge_sources s ON s.source_ref=d.source_ref
            ORDER BY d.rowid DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<KnowledgeDocument> selectPage(@Param("limit") int limit, @Param("offset") int offset);

    @Select(
            """
            SELECT d.*,CASE WHEN s.active_document_id=d.id THEN 1 ELSE 0 END AS active
            FROM knowledge_documents d LEFT JOIN knowledge_sources s ON s.source_ref=d.source_ref
            WHERE d.id=#{id}
            """)
    KnowledgeDocument selectVersion(@Param("id") String id);

    @Insert(
            """
            INSERT INTO knowledge_sources(source_ref,active_document_id)
            SELECT source_ref,id FROM knowledge_documents WHERE id=#{id}
            ON CONFLICT(source_ref) DO UPDATE SET active_document_id=excluded.active_document_id
            """)
    int activateVersion(@Param("id") String id);
}
