package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.myflow.dto.CiAnalysisDTO;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CiDiagnosisVO {
    // 诊断编号标识一次分析；同一个 Job 再分析一次，会生成新的编号。
    private UUID diagnosisId;
    private String createdAt;
    private double durationMs;
    private boolean reportSaved;
    private List<String> warnings = new ArrayList<>();

    private CiEvidenceVO evidence;
    private String diagnosisStatus;
    private String summary;
    private int modelCalls;
    private List<CiAnalysisDTO.Hypothesis> hypotheses = new ArrayList<>();
}
