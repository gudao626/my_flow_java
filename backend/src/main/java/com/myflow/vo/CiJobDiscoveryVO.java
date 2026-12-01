package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** PR 当前 head SHA 对应的有限 Actions Job 候选；只是发现结果，不是完整 CI 审计。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CiJobDiscoveryVO {
    private String prUrl;
    private String headSha;
    private String status;
    private List<Job> jobs = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Job {
        private String jobUrl;
        private String runId;
        private String jobId;
        private String name;
        private String status;
        private String conclusion;
    }
}
