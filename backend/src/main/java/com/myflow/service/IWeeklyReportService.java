package com.myflow.service;

import com.myflow.dto.WeeklyReportRequestDTO;
import com.myflow.vo.*;

import java.util.UUID;

public interface IWeeklyReportService {
    WeeklyReportVO create(WeeklyReportRequestDTO request);

    WeeklyReportVO get(UUID id);

    PageVO<WeeklyReportVO> list(int limit, int offset);

    WeeklyReportVO publish(UUID id, String approvalKey);
}
