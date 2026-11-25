package com.myflow.controller;

import com.myflow.config.FlowConfig;
import com.myflow.dto.Result;
import com.myflow.vo.ModelInfoVO;
import com.myflow.vo.ModelListVO;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequiredArgsConstructor
public class SystemController {
    private final FlowConfig config;

    @GetMapping("/health")
    public Result<Map<String, String>> health() {
        return Result.ok(Map.of("status", "healthy"));
    }

    @GetMapping("/api/models")
    public Result<ModelListVO> models() {
        ModelInfoVO model = new ModelInfoVO();
        model.setId(config.llmModel.isBlank() ? "unconfigured" : config.llmModel);
        model.setName(config.llmModel);
        model.setModel(config.llmModel);
        model.setDisplayName(config.llmModel);
        model.setDescription("当前服务端配置的模型");
        ModelListVO data = new ModelListVO();
        data.getModels().add(model);
        return Result.ok(data);
    }
}
