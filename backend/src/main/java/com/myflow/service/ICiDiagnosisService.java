package com.myflow.service;

import com.myflow.dto.CiDiagnosisDTO;
import com.myflow.vo.CiDiagnosisVO;

public interface ICiDiagnosisService {
    CiDiagnosisVO diagnose(CiDiagnosisDTO request);
}
