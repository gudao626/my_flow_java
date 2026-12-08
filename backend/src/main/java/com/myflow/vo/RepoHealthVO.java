package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 仓库健康快照：数量只代表本次有限采样，不代表仓库全部数据。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class RepoHealthVO {
    private UUID snapshotId;
    private String repoUrl;
    private String capturedAt;
    private String defaultBranch;
    private String status;
    private boolean reportSaved;
    private int issueSampleCount;
    private int prSampleCount;
    private int runSampleCount;
    private boolean issuesHasMore;
    private boolean prsHasMore;
    private boolean runsHasMore;
    private String summary;
    private List<Item> issues = new ArrayList<>();
    private List<Item> prs = new ArrayList<>();
    private List<Run> runs = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Item {
        private long number;
        private String title;
        private String url;
    }

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Run {
        private long id;
        private String name;
        private String status;
        private String conclusion;
        private String headSha;
        private String url;
    }
}
