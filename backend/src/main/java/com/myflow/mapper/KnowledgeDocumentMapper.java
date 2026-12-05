package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.KnowledgeDocument;

import org.apache.ibatis.annotations.*;

import java.util.List;

public interface KnowledgeDocumentMapper extends BaseMapper<KnowledgeDocument> {
    @Insert(
            """
INSERT IGNORE INTO knowledge_documents
(id,title,repo_url,source_ref,content_hash,content,created_at,chunk_count)
VALUES(#{id},#{title},#{repoUrl},#{sourceRef},#{contentHash},#{content},#{createdAt},#{chunkCount})
""")
    int insertIfAbsent(KnowledgeDocument document);

    @Select(
            """
            SELECT d.id,d.title,d.repo_url,d.source_ref,d.content_hash,d.created_at,d.chunk_count,
                   CASE WHEN s.active_document_id=d.id THEN 1 ELSE 0 END AS active
            FROM knowledge_documents d LEFT JOIN knowledge_sources s
              ON s.repo_url=d.repo_url AND s.source_ref=d.source_ref
            ORDER BY d.seq DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<KnowledgeDocument> selectPage(@Param("limit") int limit, @Param("offset") int offset);

    @Select(
            """
            SELECT d.*,CASE WHEN s.active_document_id=d.id THEN 1 ELSE 0 END AS active
            FROM knowledge_documents d LEFT JOIN knowledge_sources s
              ON s.repo_url=d.repo_url AND s.source_ref=d.source_ref
            WHERE d.id=#{id}
            """)
    KnowledgeDocument selectVersion(@Param("id") String id);

    @Insert(
            """
            INSERT INTO knowledge_sources(repo_url,source_ref,active_document_id)
            SELECT repo_url,source_ref,id FROM knowledge_documents WHERE id=#{id}
            ON DUPLICATE KEY UPDATE active_document_id=VALUES(active_document_id)
            """)
    int activateVersion(@Param("id") String id);
}
