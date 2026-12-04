package com.myflow.service.impl;

import com.myflow.dto.WeeklyReportRequestDTO;
import com.myflow.exception.BusinessException;
import com.myflow.mapper.WeeklyScheduleMapper;
import com.myflow.service.IWeeklyReportService;
import com.myflow.vo.WeeklyScheduleVO;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** 调度只负责选择上一完整 UTC 周并抢占任务；报告分析仍由原周报 Service 完成。 */
@Service
@RequiredArgsConstructor
@Slf4j
public class WeeklyScheduleService {
    private static final Pattern REPO =
            Pattern.compile(
                    "^https://github\\.com/[a-z0-9-]+/[a-z0-9_.-]+$", Pattern.CASE_INSENSITIVE);
    private final WeeklyScheduleMapper schedule;
    private final IWeeklyReportService reports;

    @Value("${myflow.weekly-report-repos:}")
    private String configuredRepos;

    @Value("${myflow.weekly-report-cron:0 0 9 * * MON}")
    private String cron;

    @Value("${myflow.action-approval-key:}")
    private String approvalKey;

    public static LocalDate previousCompleteWeek(Instant now) {
        LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
        return today.with(DayOfWeek.MONDAY).minusWeeks(1);
    }

    private List<String> repos() {
        List<String> result =
                Arrays.stream(configuredRepos.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .map(s -> s.replaceAll("/+$", "").toLowerCase(Locale.ROOT))
                        .distinct()
                        .toList();
        if (result.size() > 5) throw new BusinessException(503, "定时周报最多配置 5 个仓库。");
        if (result.stream()
                .anyMatch(s -> !REPO.matcher(s).matches() || s.endsWith("/.") || s.endsWith("/..")))
            throw new BusinessException(503, "WEEKLY_REPORT_REPOS 包含无效仓库主页链接。");
        return result;
    }

    public WeeklyScheduleVO status() {
        var result = new WeeklyScheduleVO();
        result.setRepos(repos());
        result.setEnabled(!result.getRepos().isEmpty());
        result.setCron(cron);
        result.setTargetWeekStart(previousCompleteWeek(Instant.now()).toString());
        result.setRecentRuns(schedule.recent());
        return result;
    }

    public WeeklyScheduleVO trigger(String suppliedKey) {
        if (approvalKey.length() < 16)
            throw new BusinessException(503, "ACTION_APPROVAL_KEY 未配置或过短，不能手动触发调度。");
        if (suppliedKey == null
                || !MessageDigest.isEqual(
                        approvalKey.getBytes(StandardCharsets.UTF_8),
                        suppliedKey.getBytes(StandardCharsets.UTF_8)))
            throw new BusinessException(403, "人工确认密钥无效。");
        runPreviousWeek();
        return status();
    }

    @Scheduled(cron = "${myflow.weekly-report-cron:0 0 9 * * MON}", zone = "Asia/Shanghai")
    public void scheduledRun() {
        runPreviousWeek();
    }

    void runPreviousWeek() {
        String week = previousCompleteWeek(Instant.now()).toString();
        for (String repo : repos()) {
            String startedAt = Instant.now().toString();
            try {
                if (schedule.claim(repo, week, startedAt) != 1) continue;
            } catch (RuntimeException e) {
                log.warn("Weekly schedule claim failed for repo={} week={}", repo, week);
                continue;
            }
            String state = "failed", reportId = null;
            try {
                var request = new WeeklyReportRequestDTO();
                request.setRepoUrl(repo);
                request.setWeekStart(week);
                var report = reports.create(request);
                if (report.isReportSaved()) {
                    // 只有真正落到 weekly_reports 的报告 ID 才能作为可查询外键记录。
                    reportId = report.getReportId().toString();
                    state = report.getStatus();
                } else {
                    state = "save_failed";
                }
            } catch (RuntimeException e) {
                // 模型调用可能已经收费；不自动重试，保留失败状态供人工检查。
                log.warn("Weekly schedule generation failed for repo={} week={}", repo, week);
            } finally {
                try {
                    schedule.finish(repo, week, state, Instant.now().toString(), reportId);
                } catch (RuntimeException e) {
                    log.warn(
                            "Weekly schedule status update failed for repo={} week={}", repo, week);
                }
            }
        }
    }
}
