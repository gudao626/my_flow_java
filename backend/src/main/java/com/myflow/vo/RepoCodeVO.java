package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 一次只返回一个目录或一个文件窗口，避免整仓库代码进入模型上下文。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class RepoCodeVO {
    private String repoUrl;
    private String commitSha;
    private String path;
    private String kind;
    private String sourceUrl;
    private boolean truncated;
    private int startLine;
    private int nextLine;
    private int totalLines;
    private List<Entry> entries = new ArrayList<>();
    private List<Line> lines = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Entry {
        private String path;
        private String type;
        private long size;
    }

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Line {
        private int number;
        private String text;
    }
}
