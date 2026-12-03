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
    @MockBean ChatModel model;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add(
                "myflow.database",
                () -> "target/test-data/weekly-" + UUID.randomUUID() + ".sqlite3");
        registry.add("myflow.action-approval-key", () -> "weekly-test-approval-key");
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
}
