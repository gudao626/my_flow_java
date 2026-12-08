package com.myflow.service.impl;

import com.myflow.config.FlowConfig;
import com.myflow.entity.ActionDraft;
import com.myflow.exception.BusinessException;
import com.myflow.github.GitHubClient;
import com.myflow.github.IssueEvidenceCollector;
import com.myflow.mapper.ActionDraftMapper;
import com.myflow.service.IActionDraftService;
import com.myflow.utils.PageUtils;
import com.myflow.vo.ActionDraftVO;
import com.myflow.vo.PageVO;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;

@Service
public class ActionDraftServiceImpl implements IActionDraftService {
    private final ActionDraftMapper records;
    private final GitHubClient github;
    private final FlowConfig config;
    private final String approvalKey;

    public ActionDraftServiceImpl(
            ActionDraftMapper records,
            GitHubClient github,
            FlowConfig config,
            @Value("${myflow.action-approval-key:}") String approvalKey) {
        this.records = records;
        this.github = github;
        this.config = config;
        this.approvalKey = approvalKey;
    }

    @Override
    public ActionDraftVO create(String issueUrl, String body) {
        var issue = IssueEvidenceCollector.parse(issueUrl);
        String text = body == null ? "" : body.trim();
        if (text.isBlank() || text.length() > 5000)
            throw new BusinessException(422, "评论草稿长度需为 1～5000 字符。");
        requireOpenIssue(issue);
        var draft = new ActionDraft();
        draft.setId(UUID.randomUUID().toString());
        draft.setIssueUrl(issue.url());
        draft.setBody(text);
        draft.setStatus("pending");
        draft.setCreatedAt(Instant.now().toString());
        draft.setUpdatedAt(draft.getCreatedAt());
        if (records.insert(draft) != 1)
            throw new BusinessException(503, "评论草稿保存失败，没有执行 GitHub 写操作。");
        return toVO(draft);
    }

    private void requireOpenIssue(IssueEvidenceCollector.Issue issue) {
        var data = github.get(issue.path()).body();
        if (data.has("pull_request")
                || data.path("number").asLong(-1) != issue.number()
                || !"open".equals(data.path("state").asText()))
            throw new BusinessException(409, "目标不是当前开放的 Issue，请核对链接与状态。");
    }

    @Override
    public ActionDraftVO get(String id) {
        var row = records.selectById(id);
        if (row == null) throw new BusinessException(404, "评论草稿不存在。");
        return toVO(row);
    }

    @Override
    public PageVO<ActionDraftVO> list(int limit, int offset) {
        PageUtils.check(limit, offset);
        return new PageVO<>(
                records.selectCount(null),
                limit,
                offset,
                records.selectHistory(limit, offset).stream().map(this::toVO).toList());
    }

    @Override
    public ActionDraftVO confirm(String id, String suppliedKey) {
        // 写操作双门禁：独立人工密钥 + GitHub 写权限。缺一则不领取草稿。
        if (approvalKey.length() < 16)
            throw new BusinessException(503, "ACTION_APPROVAL_KEY 未配置或过短，禁止执行写操作。");
        if (suppliedKey == null
                || !MessageDigest.isEqual(
                        approvalKey.getBytes(StandardCharsets.UTF_8),
                        suppliedKey.getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException(403, "人工确认密钥无效。");
        if (config.githubToken.isBlank())
            throw new BusinessException(503, "GITHUB_TOKEN 未配置，禁止发布评论。");
        var draft = records.selectById(id);
        if (draft == null) throw new BusinessException(404, "评论草稿不存在。");
        if (!"pending".equals(draft.getStatus()))
            throw new BusinessException(409, "草稿不是待确认状态，禁止再次发布。");
        var issue = IssueEvidenceCollector.parse(draft.getIssueUrl());
        requireOpenIssue(issue);
        // 原子领取：两个确认请求只有一个能从 pending 转为 executing。
        if (records.claim(id, Instant.now().toString()) != 1)
            throw new BusinessException(409, "草稿已被确认或取消，禁止重复发布。");
        try {
            long commentId = github.postIssueComment(issue, draft.getBody());
            String commentUrl = issue.url() + "#issuecomment-" + commentId;
            if (records.finish(id, "published", commentUrl, Instant.now().toString()) != 1)
                throw new BusinessException(503, "评论可能已发布，但本地状态保存失败；请人工到 GitHub 核对。");
        } catch (RuntimeException e) {
            // 网络超时可能发生在 GitHub 已写入之后；绝不自动重试。
            try {
                if (records.finish(id, "unknown", null, Instant.now().toString()) != 1)
                    throw new BusinessException(503, "发布结果待核对，本地状态更新失败；请到 GitHub 核对。");
            } catch (RuntimeException storageFailure) {
                throw new BusinessException(503, "发布结果待核对，本地状态更新失败；请到 GitHub 核对。");
            }
        }
        return get(id);
    }

    @Override
    public ActionDraftVO cancel(String id) {
        if (records.cancel(id, Instant.now().toString()) != 1)
            throw new BusinessException(409, "仅待确认草稿可取消。");
        return get(id);
    }

    private ActionDraftVO toVO(ActionDraft row) {
        var value = new ActionDraftVO();
        value.setId(row.getId());
        value.setIssueUrl(row.getIssueUrl());
        value.setBody(row.getBody());
        value.setStatus(row.getStatus());
        value.setCreatedAt(row.getCreatedAt());
        value.setUpdatedAt(row.getUpdatedAt());
        value.setCommentUrl(row.getCommentUrl());
        return value;
    }
}
