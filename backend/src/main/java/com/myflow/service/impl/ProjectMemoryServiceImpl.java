package com.myflow.service.impl;

import com.myflow.config.FlowConfig;
import com.myflow.entity.ProjectMemory;
import com.myflow.exception.BusinessException;
import com.myflow.mapper.ProjectMemoryMapper;
import com.myflow.service.IProjectMemoryService;
import com.myflow.utils.KnowledgeText;
import com.myflow.utils.PageUtils;
import com.myflow.utils.TextSanitizer;
import com.myflow.vo.PageVO;
import com.myflow.vo.ProjectMemoryVO;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ProjectMemoryServiceImpl implements IProjectMemoryService {
    private static final Pattern REPO =
            Pattern.compile(
                    "^https://github\\.com/([A-Za-z0-9-]+)/([A-Za-z0-9_.-]+?)/?$",
                    Pattern.CASE_INSENSITIVE);
    private final ProjectMemoryMapper records;
    private final FlowConfig config;
    private final String approvalKey;

    public ProjectMemoryServiceImpl(
            ProjectMemoryMapper records,
            FlowConfig config,
            @Value("${myflow.action-approval-key:}") String approvalKey) {
        this.records = records;
        this.config = config;
        this.approvalKey = approvalKey;
    }

    private String canonicalRepo(String value) {
        var m = REPO.matcher(value == null ? "" : value.trim());
        if (!m.matches() || m.group(2).equals(".") || m.group(2).equals(".."))
            throw new BusinessException(422, "请提供 GitHub 仓库主页链接。");
        // GitHub owner/repo 不区分大小写；统一小写后作为数据库隔离键。
        return ("https://github.com/" + m.group(1) + "/" + m.group(2)).toLowerCase(Locale.ROOT);
    }

    @Override
    @Transactional
    public ProjectMemoryVO propose(String repoUrl, String content, String sourceRef) {
        String repo = canonicalRepo(repoUrl);
        String clean = TextSanitizer.redact(content == null ? "" : content, config).trim();
        String source = TextSanitizer.redact(sourceRef == null ? "" : sourceRef, config).trim();
        if (clean.isBlank() || clean.length() > 2000 || source.isBlank() || source.length() > 1000)
            throw new BusinessException(422, "记忆内容需为 1～2000 字，来源需为 1～1000 字。");
        if (KnowledgeText.terms(clean).isEmpty())
            throw new BusinessException(422, "记忆需包含可检索的中文或英文词语。");
        var row = new ProjectMemory();
        row.setId(UUID.randomUUID().toString());
        row.setRepoUrl(repo);
        row.setContent(clean);
        row.setSourceRef(source);
        row.setStatus("pending");
        row.setCreatedAt(Instant.now().toString());
        if (records.insert(row) != 1) throw new BusinessException(503, "记忆候选保存失败。");
        return toVO(row);
    }

    private void requireApproval(String supplied) {
        if (approvalKey.length() < 16)
            throw new BusinessException(503, "ACTION_APPROVAL_KEY 未配置或过短，不能审批记忆。");
        if (supplied == null
                || !MessageDigest.isEqual(
                        approvalKey.getBytes(StandardCharsets.UTF_8),
                        supplied.getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException(403, "人工审批密钥无效。");
    }

    @Override
    @Transactional
    public ProjectMemoryVO approve(String id, String key) {
        requireApproval(key);
        var row = records.selectById(id);
        if (row == null) throw new BusinessException(404, "记忆候选不存在。");
        if (records.approve(id, Instant.now().toString()) != 1)
            throw new BusinessException(409, "只有待审批候选可以批准。");
        // 状态与索引在同一事务；索引失败会回滚批准，避免状态和召回范围不一致。
        var counts = KnowledgeText.frequencies(KnowledgeText.terms(row.getContent()));
        if (records.index(id, counts) != counts.size())
            throw new BusinessException(503, "记忆索引写入失败。");
        return get(id);
    }

    @Override
    @Transactional
    public ProjectMemoryVO revoke(String id, String key) {
        requireApproval(key);
        if (records.revoke(id, Instant.now().toString()) != 1)
            throw new BusinessException(409, "只有已批准记忆可以撤销。");
        records.removeIndex(id);
        return get(id);
    }

    @Override
    public ProjectMemoryVO get(String id) {
        var row = records.selectById(id);
        if (row == null) throw new BusinessException(404, "记忆不存在。");
        return toVO(row);
    }

    @Override
    @Transactional(readOnly = true)
    public PageVO<ProjectMemoryVO> list(int limit, int offset) {
        PageUtils.check(limit, offset);
        return new PageVO<>(
                records.selectCount(null),
                limit,
                offset,
                records.selectHistory(limit, offset).stream().map(this::toVO).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public ProjectMemoryVO.Search search(String repoUrl, String query, int limit) {
        String repo = canonicalRepo(repoUrl);
        if (query == null || query.isBlank() || query.length() > 200 || limit < 1 || limit > 5)
            throw new BusinessException(422, "检索词需为 1～200 字，limit 需为 1～5。");
        var terms = KnowledgeText.terms(query).stream().distinct().limit(12).toList();
        if (terms.isEmpty()) throw new BusinessException(422, "检索词需包含中文、英文或数字。");
        var result = new ProjectMemoryVO.Search();
        result.setRepoUrl(repo);
        result.setQuery(query.trim());
        result.setHits(
                (terms.isEmpty() ? java.util.List.<ProjectMemory>of() : records.search(repo, terms, limit)).stream()
                        .map(this::toVO)
                        .toList());
        result.setStatus(result.getHits().isEmpty() ? "empty" : "matched");
        return result;
    }

    private ProjectMemoryVO toVO(ProjectMemory row) {
        var result = new ProjectMemoryVO();
        result.setId(row.getId());
        result.setRepoUrl(row.getRepoUrl());
        result.setContent(row.getContent());
        result.setSourceRef(row.getSourceRef());
        result.setStatus(row.getStatus());
        result.setCreatedAt(row.getCreatedAt());
        result.setDecidedAt(row.getDecidedAt());
        return result;
    }
}
