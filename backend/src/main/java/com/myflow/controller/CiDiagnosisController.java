package com.myflow.controller;

import com.myflow.dto.CiDiagnosisDTO;
import com.myflow.dto.Result;
import com.myflow.service.ICiDiagnosisService;
import com.myflow.vo.CiDiagnosisVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ci")
@RequiredArgsConstructor
public class CiDiagnosisController {
    private final ICiDiagnosisService ciDiagnosisService;

    @PostMapping("/diagnoses")
    public Result<CiDiagnosisVO> diagnose(@Valid @RequestBody CiDiagnosisDTO request) {
        return Result.ok(ciDiagnosisService.diagnose(request));
    }
}
