package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.myflow.common.Jsons;
import com.myflow.dto.WeeklyReportRequestDTO;
import com.myflow.entity.RepoHealthRecord;
import com.myflow.exception.BusinessException;
import com.myflow.llm.ChatModel;
import com.myflow.mapper.RepoHealthRecordMapper;
import com.myflow.service.IKnowledgeService;
import com.myflow.service.IWeeklyReportService;
import com.myflow.service.impl.WeeklyScheduleService;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.*;
import java.util.UUID;

@SpringBootTest
class WeeklyReportTest {
    @Autowired IWeeklyReportService reports;
    @Autowired IKnowledgeService knowledge;
    @Autowired RepoHealthRecordMapper health;
    @Autowired WeeklyScheduleService schedule;
    @MockBean ChatModel model;

    @Test
    void previousWeekUsesUtcBoundary() {
        Assertions.assertEquals(
                LocalDate.parse("2026-11-30"),
                WeeklyScheduleService.previousCompleteWeek(Instant.parse("2026-12-07T01:00:00Z")));
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        MysqlTestDatabase.register(registry);
        registry.add("myflow.action-approval-key", () -> "weekly-test-approval-key");
        registry.add("myflow.weekly-report-repos", () -> "https://github.com/demo/scheduled");
    }

    @Test
    void generatesCitedDraftThenPublishesSameReportToKnowledge() {
        String id = UUID.randomUUID().toString();
        LocalDate monday = LocalDate.now(ZoneOffset.UTC).with(DayOfWeek.MONDAY);
        var row = new RepoHealthRecord();
        row.setId(id);
        row.setSourceUrl("https://github.com/demo/repo");
        row.setStatus("available");
        row.setCreatedAt(monday.atStartOfDay().plusHours(1).toInstant(ZoneOffset.UTC).toString());
        row.setPayload(Jsons.obj().put("summary", "开放 Issue 样本 2 条").toString());
        health.insert(row);
        // 仓库名前缀相似也不能混入当前仓库的周报。
        var other = new RepoHealthRecord();
        other.setId(UUID.randomUUID().toString());
        other.setSourceUrl("https://github.com/demo/repo2");
        other.setStatus("available");
        other.setCreatedAt(row.getCreatedAt());
        other.setPayload(row.getPayload());
        health.insert(other);
        String source = "health:" + id;
        String point = "{\"text\":\"已收集仓库状态\",\"source_ids\":[\"" + source + "\"]}";
        when(model.complete(any(), isNull(), eq(false)))
                .thenReturn(
                        Jsons.obj()
                                .put(
                                        "content",
                                        "{\"summary\":\"本周报告摘要\",\"highlights\":["
                                                + point
                                                + "],\"risks\":[],\"next_actions\":[]}"));

        var request = new WeeklyReportRequestDTO();
        request.setRepoUrl("https://github.com/demo/repo");
        request.setWeekStart(monday.toString());
        var draft = reports.create(request);
        Assertions.assertTrue(draft.isReportSaved());
        Assertions.assertEquals(1, draft.getSources().size());
        Assertions.assertEquals(source, draft.getHighlights().get(0).getSourceIds().get(0));
        Assertions.assertThrows(
                BusinessException.class, () -> reports.publish(draft.getReportId(), "wrong"));
        var published = reports.publish(draft.getReportId(), "weekly-test-approval-key");
        Assertions.assertEquals("published", published.getStatus());
        Assertions.assertEquals(
                published.getKnowledgeDocumentId(),
                reports.publish(draft.getReportId(), "weekly-test-approval-key")
                        .getKnowledgeDocumentId());
        var document = knowledge.getDocument(UUID.fromString(published.getKnowledgeDocumentId()));
        Assertions.assertEquals(request.getRepoUrl(), document.getRepoUrl());
        Assertions.assertTrue(document.getContent().contains(source));
        Assertions.assertTrue(document.isActive());
        verify(model, times(1)).complete(any(), isNull(), eq(false));
    }

    @Test
    void rejectsFabricatedCitationBeforeSaving() {
        LocalDate monday = LocalDate.now(ZoneOffset.UTC).with(DayOfWeek.MONDAY);
        var row = new RepoHealthRecord();
        row.setId(UUID.randomUUID().toString());
        row.setSourceUrl("https://github.com/demo/reject");
        row.setStatus("available");
        row.setCreatedAt(monday.atStartOfDay().plusHours(1).toInstant(ZoneOffset.UTC).toString());
        row.setPayload(Jsons.obj().put("summary", "已采集状态").toString());
        health.insert(row);
        var request = new WeeklyReportRequestDTO();
        request.setRepoUrl("https://github.com/demo/reject");
        request.setWeekStart(monday.toString());
        when(model.complete(any(), isNull(), eq(false)))
                .thenReturn(
                        Jsons.obj()
                                .put(
                                        "content",
                                        "{\"summary\":\"摘要\",\"highlights\":[{\"text\":\"虚构\",\"source_ids\":[\"fake\"]}],\"risks\":[],\"next_actions\":[]}"));
        Assertions.assertThrows(BusinessException.class, () -> reports.create(request));
    }

    @Test
    void scheduledDraftIsClaimedOnceAndNeverAutoPublished() {
        LocalDate week = WeeklyScheduleService.previousCompleteWeek(Instant.now());
        var row = new RepoHealthRecord();
        row.setId(UUID.randomUUID().toString());
        row.setSourceUrl("https://github.com/demo/scheduled");
        row.setStatus("available");
        row.setCreatedAt(week.atStartOfDay().plusHours(1).toInstant(ZoneOffset.UTC).toString());
        row.setPayload(Jsons.obj().put("summary", "已保存的仓库快照").toString());
        health.insert(row);
        String source = "health:" + row.getId();
        when(model.complete(any(), isNull(), eq(false)))
                .thenReturn(
                        Jsons.obj()
                                .put(
                                        "content",
                                        "{\"summary\":\"需人工核对\",\"highlights\":[{\"text\":\"本周有快照\",\"source_ids\":[\""
                                                + source
                                                + "\"]}],\"risks\":[],\"next_actions\":[]}"));

        Assertions.assertThrows(BusinessException.class, () -> schedule.trigger("wrong"));
        var first = schedule.trigger("weekly-test-approval-key");
        var second = schedule.trigger("weekly-test-approval-key");
        var run =
                first.getRecentRuns().stream()
                        .filter(
                                item ->
                                        "https://github.com/demo/scheduled"
                                                .equals(item.getRepoUrl()))
                        .findFirst()
                        .orElseThrow();
        Assertions.assertEquals("draft", run.getStatus());
        Assertions.assertEquals(run.getReportId(), second.getRecentRuns().get(0).getReportId());
        Assertions.assertEquals(
                "draft", reports.get(UUID.fromString(run.getReportId())).getStatus());
        verify(model, times(1)).complete(any(), isNull(), eq(false));
    }
}
