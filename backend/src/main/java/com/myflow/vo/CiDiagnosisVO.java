package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.myflow.dto.CiAnalysisDTO;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CiDiagnosisVO {
    private CiEvidenceVO evidence;
    private String diagnosisStatus;
    private String summary;
    private int modelCalls;
    private List<CiAnalysisDTO.Hypothesis> hypotheses = new ArrayList<>();
}
