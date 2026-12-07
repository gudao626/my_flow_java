package com.myflow.service.impl;

import com.myflow.config.FlowConfig;
import com.myflow.dto.KnowledgeImportDTO;
import com.myflow.entity.KnowledgeDocument;
import com.myflow.exception.BusinessException;
import com.myflow.mapper.KnowledgeChunkMapper;
import com.myflow.mapper.KnowledgeDocumentMapper;
import com.myflow.service.IKnowledgeService;
import com.myflow.service.HybridKnowledgeRanker;
import com.myflow.llm.EmbeddingService;
import com.myflow.llm.RerankService;
import com.myflow.utils.*;
import com.myflow.vo.*;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class KnowledgeServiceImpl implements IKnowledgeService {
    private final KnowledgeDocumentMapper documents;
    private final KnowledgeChunkMapper chunks;
    private final FlowConfig config;
    private final HybridKnowledgeRanker ranker;
    private final EmbeddingService embeddingService;
    private final RerankService rerankService;

    @Override
    @Transactional
    public KnowledgeDocumentVO importDocument(KnowledgeImportDTO request) {
        String content =
                TextSanitizer.redact(request.getContent(), config)
                        .replace("\r\n", "\n")
                        .replace('\r', '\n');
        var document = new KnowledgeDocument();
        document.setTitle(TextSanitizer.redact(request.getTitle(), config).strip());
        document.setRepoUrl(GitHubRepoScope.optional(request.getRepoUrl()));
        document.setSourceRef(TextSanitizer.redact(request.getSourceRef(), config).strip());
        if (content.isBlank() || document.getTitle().isBlank() || document.getSourceRef().isBlank())
            throw new BusinessException(422, "脱敏后的标题、来源和正文不能为空。");
        document.setContent(content);
        document.setContentHash(hash(content));
        // 相同标题、来源和脱敏文本得到相同 ID，重复导入不重复分段或建立索引。
        String identity = (document.getRepoUrl().isEmpty() ? "" : document.getRepoUrl() + "\0")
                + document.getTitle() + "\0" + document.getSourceRef() + "\0" + content;
        document.setId(
                UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString());
        document.setCreatedAt(Instant.now().toString());
        List<KnowledgeDocument.Chunk> parts = KnowledgeText.split(document.getId(), content);
        document.setChunkCount(parts.size());
        if (documents.insertIfAbsent(document) == 0)
            // 重复导入只复用，不把旧版悄悄切回当前版本。
            return toVO(documents.selectVersion(document.getId()), true);
        // 三种数据必须同时提交：文档、片段、全文索引；任意一步失败都会回滚。
        var embeddings = embeddingService.embedBatch(parts.stream().map(KnowledgeDocument.Chunk::getContent).toList());
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            // 导入时保存向量，查询不需要重复编码；旧数据没有该列时会在查询阶段使用兼容基线。
            part.setEmbeddingJson(KnowledgeEmbedding.serialize(embeddings.get(i)));
            var counts = KnowledgeText.frequencies(KnowledgeText.terms(part.getContent()));
            if (chunks.insert(part) != 1
                    || (!counts.isEmpty() && chunks.insertIndex(part.getId(), counts) != counts.size()))
                throw new BusinessException(503, "文档索引写入失败。");
        }
        // 所有片段与索引写好后才切换指针；若事务失败，旧版继续生效。
        if (documents.activateVersion(document.getId()) < 1)
            throw new BusinessException(503, "当前文档版本设置失败。");
        document.setActive(true);
        return toVO(document, false);
    }

    @Override
    public KnowledgeDocumentVO getDocument(UUID id) {
        var document = documents.selectVersion(id.toString());
        if (document == null) throw new BusinessException(404, "知识文档不存在。");
        return toVO(document, false);
    }

    @Override
    @Transactional
    public KnowledgeDocumentVO activateVersion(UUID id) {
        // 单条写语句从真实文档中读取 source_ref，浏览器不能伪造来源指向其他文档。
        // 先写后读，也避免先读取旧状态再升级为写事务带来的竞争窗口。
        // MySQL 的 UPSERT：插入返回 1，更新返回 2，重复选择同一版本可能返回 0。
        int changed = documents.activateVersion(id.toString());
        if (changed == 0 && documents.selectVersion(id.toString()) == null)
            throw new BusinessException(404, "知识文档不存在。");
        return toVO(documents.selectVersion(id.toString()), false);
    }

    @Override
    @Transactional(readOnly = true)
    public PageVO<KnowledgeDocumentVO> queryPage(int limit, int offset) {
        PageUtils.check(limit, offset);
        return new PageVO<>(
                documents.selectCount(null),
                limit,
                offset,
                documents.selectPage(limit, offset).stream().map(row -> toVO(row, false)).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public KnowledgeSearchVO search(String query, int limit) {
        return search(query, limit, null);
    }

    @Override
    @Transactional(readOnly = true)
    public KnowledgeSearchVO search(String query, int limit, String repoUrl) {
        if (query == null || query.isBlank() || query.length() > 500 || limit < 1 || limit > 10)
            throw new BusinessException(422, "检索词须为 1～500 字符，limit 须为 1～10。");
        // 查询去重并限制词数；索引保留每个词的出现次数用于排序。
        var terms = KnowledgeText.terms(query).stream().distinct().limit(16).toList();
        if (terms.isEmpty()) throw new BusinessException(422, "检索词需包含中文、英文或数字。");
        String scope = GitHubRepoScope.optional(repoUrl);
        var result = new KnowledgeSearchVO();
        result.setQuery(query.strip());
        result.setRepoUrl(scope);
        result.setTerms(terms);
        result.setEmbeddingMode(embeddingService.mode());
        result.setRerankMode(rerankService.mode());
        result.setEngine("mysql_bm25_" + embeddingService.mode() + "_rrf_rerank");
        int candidateLimit = Math.min(50, Math.max(20, limit * 4));
        var lexicalHits = chunks.search(scope, terms, candidateLimit);
        var vectorCandidates = chunks.selectActiveChunks(scope, 2000);
        result.setHits(ranker.rank(query, terms, lexicalHits, vectorCandidates, limit));
        result.setStatus(result.getHits().isEmpty() ? "empty" : "matched");
        for (var hit : result.getHits())
            hit.setCitationId("K:" + hit.getDocumentId() + ":" + hit.getChunkIndex());
        return result;
    }

    private KnowledgeDocumentVO toVO(KnowledgeDocument row, boolean exists) {
        var result = new KnowledgeDocumentVO();
        result.setDocumentId(row.getId());
        result.setTitle(row.getTitle());
        result.setRepoUrl(row.getRepoUrl());
        result.setSourceRef(row.getSourceRef());
        result.setContentHash(row.getContentHash());
        result.setCreatedAt(row.getCreatedAt());
        result.setChunkCount(row.getChunkCount());
        result.setAlreadyExists(exists);
        result.setActive(row.isActive());
        result.setContent(row.getContent());
        return result;
    }

    private static String hash(String text) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
