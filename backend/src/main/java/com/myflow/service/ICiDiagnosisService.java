package com.myflow.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.myflow.dto.CiDiagnosisDTO;
import com.myflow.entity.CiDiagnosisRecord;
import com.myflow.vo.CiDiagnosisVO;
import com.myflow.vo.CiEvidenceVO;
import com.myflow.vo.PageVO;

import java.util.UUID;

public interface ICiDiagnosisService extends IService<CiDiagnosisRecord> {
    CiDiagnosisVO diagnose(CiDiagnosisDTO request);

    // 仅供内部工作流复用已采集且已核验版本的证据，不新增外部 HTTP 入口。
    CiDiagnosisVO diagnoseEvidence(CiEvidenceVO evidence);

    CiDiagnosisVO getDiagnosis(UUID id);

    PageVO<CiDiagnosisVO> queryPage(int limit, int offset, String jobUrl);
}
