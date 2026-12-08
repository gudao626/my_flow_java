package com.myflow.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ActionDraftRequestDTO {
    @NotBlank
    @Size(max = 1000)
    private String issueUrl;

    @NotBlank
    @Size(max = 5000)
    private String body;
}
