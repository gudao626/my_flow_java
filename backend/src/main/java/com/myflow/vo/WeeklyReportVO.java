package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.*;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class WeeklyReportVO {
    private UUID reportId;
    private String repoUrl;
    private String weekStart;
    private String weekEnd;
    private String createdAt;
    private String status = "draft";
    private boolean reportSaved;
    private String knowledgeDocumentId;
    private String summary;
    private int modelCalls;
    private List<Source> sources = new ArrayList<>();
    private List<Point> highlights = new ArrayList<>();
    private List<Point> risks = new ArrayList<>();
    private List<Point> nextActions = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Source {
        private String id;
        private String kind;
        private String url;
        private String createdAt;
        private String excerpt;
    }

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Point {
        private String text;
        private List<String> sourceIds = new ArrayList<>();
    }
}
