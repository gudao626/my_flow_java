package com.myflow.controller;

import com.myflow.dto.CiDiagnosisDTO;
import com.myflow.dto.Result;
import com.myflow.service.ICiDiagnosisService;
import com.myflow.vo.CiDiagnosisVO;
import com.myflow.vo.PageVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/ci")
@RequiredArgsConstructor
public class CiDiagnosisController {
    private final ICiDiagnosisService ciDiagnosisService;

    @PostMapping("/diagnoses")
    public Result<CiDiagnosisVO> diagnose(@Valid @RequestBody CiDiagnosisDTO request) {
        return Result.ok(ciDiagnosisService.diagnose(request));
    }

    // GET 只读取已保存报告，不查询 GitHub，也不重新调用模型。
    @GetMapping("/diagnoses")
    public Result<PageVO<CiDiagnosisVO>> queryPage(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(name = "job_url", required = false) String jobUrl) {
        return Result.ok(ciDiagnosisService.queryPage(limit, offset, jobUrl));
    }

    @GetMapping("/diagnoses/{id}")
    public Result<CiDiagnosisVO> getById(@PathVariable UUID id) {
        return Result.ok(ciDiagnosisService.getDiagnosis(id));
    }
}
