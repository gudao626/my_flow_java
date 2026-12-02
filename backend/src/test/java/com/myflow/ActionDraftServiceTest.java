package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.myflow.common.Jsons;
import com.myflow.config.FlowConfig;
import com.myflow.entity.ActionDraft;
import com.myflow.exception.BusinessException;
import com.myflow.github.GitHubClient;
import com.myflow.mapper.ActionDraftMapper;
import com.myflow.service.impl.ActionDraftServiceImpl;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ActionDraftServiceTest {
    private final ActionDraftMapper records = mock(ActionDraftMapper.class);
    private final GitHubClient github = mock(GitHubClient.class);
    private final String url = "https://github.com/o/r/issues/4";
    private final String path = "/repos/o/r/issues/4";
    private final String key = "local-approval-key-123";
    private ActionDraftServiceImpl service;

    @BeforeEach
    void setup() {
        service =
                new ActionDraftServiceImpl(
                        records,
                        github,
                        new FlowConfig("", "", "", "fake-github-token", "unused"),
                        key);
        when(github.get(path))
                .thenReturn(
                        new GitHubClient.Result(
                                Jsons.obj().put("number", 4).put("state", "open"), false));
    }

    private ActionDraft pending() {
        var row = new ActionDraft();
        row.setId("draft-id");
        row.setIssueUrl(url);
        row.setBody("请补充复现步骤。");
        row.setStatus("pending");
        return row;
    }

    @Test
    void creatingDraftNeverCallsGithubWrite() {
        when(records.insert(any(ActionDraft.class))).thenReturn(1);
        var draft = service.create(url, "请补充复现步骤。");
        Assertions.assertEquals("pending", draft.getStatus());
        verify(github, never()).postIssueComment(any(), anyString());
    }

    @Test
    void wrongApprovalKeyCannotClaimOrPost() {
        Assertions.assertThrows(
                BusinessException.class, () -> service.confirm("draft-id", "wrong"));
        verify(records, never()).claim(anyString(), anyString());
        verify(github, never()).postIssueComment(any(), anyString());
    }

    @Test
    void atomicClaimPreventsDuplicatePost() {
        when(records.selectById("draft-id")).thenReturn(pending());
        when(records.claim(eq("draft-id"), anyString())).thenReturn(0);
        Assertions.assertThrows(BusinessException.class, () -> service.confirm("draft-id", key));
        verify(github, never()).postIssueComment(any(), anyString());
    }

    @Test
    void uncertainGithubResultStaysUnknownAndIsNeverRetried() {
        var unknown = pending();
        unknown.setStatus("unknown");
        when(records.selectById("draft-id")).thenReturn(pending(), unknown);
        when(records.claim(eq("draft-id"), anyString())).thenReturn(1);
        when(github.postIssueComment(any(), anyString()))
                .thenThrow(new BusinessException(504, "timeout"));
        when(records.finish(eq("draft-id"), eq("unknown"), isNull(), anyString())).thenReturn(1);
        var result = service.confirm("draft-id", key);
        Assertions.assertEquals("unknown", result.getStatus());
        verify(github, times(1)).postIssueComment(any(), anyString());
    }

    @Test
    void approvedPendingDraftPublishesExactlyItsStoredBodyOnce() {
        var published = pending();
        published.setStatus("published");
        published.setCommentUrl(url + "#issuecomment-99");
        when(records.selectById("draft-id")).thenReturn(pending(), published);
        when(records.claim(eq("draft-id"), anyString())).thenReturn(1);
        when(github.postIssueComment(any(), eq("请补充复现步骤。"))).thenReturn(99L);
        when(records.finish(
                        eq("draft-id"), eq("published"), eq(url + "#issuecomment-99"), anyString()))
                .thenReturn(1);

        var result = service.confirm("draft-id", key);
        Assertions.assertEquals("published", result.getStatus());
        Assertions.assertEquals(url + "#issuecomment-99", result.getCommentUrl());
        verify(github, times(1)).postIssueComment(any(), eq("请补充复现步骤。"));
    }
}
