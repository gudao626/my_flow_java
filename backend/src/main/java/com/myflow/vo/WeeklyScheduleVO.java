package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 只展示调度配置与结果，不包含人工确认密钥。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class WeeklyScheduleVO {
    private boolean enabled;
    private String cron;
    private String zone = "Asia/Shanghai";
    private String targetWeekStart;
    private List<String> repos = new ArrayList<>();
    private List<Run> recentRuns = new ArrayList<>();

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Run {
        private String repoUrl;
        private String weekStart;
        private String status;
        private String startedAt;
        private String finishedAt;
        private String reportId;
    }
}
