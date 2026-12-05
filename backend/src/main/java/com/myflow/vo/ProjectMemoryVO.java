package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ProjectMemoryVO {
    private String id;
    private String repoUrl;
    private String content;
    private String sourceRef;
    private String status;
    private String createdAt;
    private String decidedAt;

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Search {
        private String repoUrl;
        private String query;
        private String status;
        private List<ProjectMemoryVO> hits = new ArrayList<>();
    }
}
