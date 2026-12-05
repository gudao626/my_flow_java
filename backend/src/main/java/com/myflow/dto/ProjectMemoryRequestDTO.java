package com.myflow.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.*;

import lombok.Data;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ProjectMemoryRequestDTO {
    @NotBlank
    @Size(max = 1000)
    private String repoUrl;

    @NotBlank
    @Size(max = 2000)
    private String content;

    @NotBlank
    @Size(max = 1000)
    private String sourceRef;
}
