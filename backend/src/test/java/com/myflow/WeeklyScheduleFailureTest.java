package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.myflow.mapper.WeeklyScheduleMapper;
import com.myflow.service.IWeeklyReportService;
import com.myflow.service.impl.WeeklyScheduleService;
import com.myflow.vo.WeeklyReportVO;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

class WeeklyScheduleFailureTest {
    private static final String REPO = "https://github.com/demo/repo";

    private WeeklyScheduleService service(
            WeeklyScheduleMapper mapper, IWeeklyReportService reports) {
        var service = new WeeklyScheduleService(mapper, reports);
        ReflectionTestUtils.setField(service, "configuredRepos", REPO);
        return service;
    }

    @Test
    void unsavedReportIdIsNotStoredAsIfReportExists() {
        var mapper = mock(WeeklyScheduleMapper.class);
        var reports = mock(IWeeklyReportService.class);
        when(mapper.claim(eq(REPO), anyString(), anyString())).thenReturn(1);
        var unsaved = new WeeklyReportVO();
        unsaved.setReportId(UUID.randomUUID());
        unsaved.setReportSaved(false);
        when(reports.create(any())).thenReturn(unsaved);

        service(mapper, reports).scheduledRun();

        verify(mapper).finish(eq(REPO), anyString(), eq("save_failed"), anyString(), isNull());
    }

    @Test
    void generationExceptionKeepsNullReportIdAndFailedStatus() {
        var mapper = mock(WeeklyScheduleMapper.class);
        var reports = mock(IWeeklyReportService.class);
        when(mapper.claim(eq(REPO), anyString(), anyString())).thenReturn(1);
        when(reports.create(any())).thenThrow(new IllegalStateException("model failed"));

        service(mapper, reports).scheduledRun();

        verify(mapper).finish(eq(REPO), anyString(), eq("failed"), anyString(), isNull());
    }
}
