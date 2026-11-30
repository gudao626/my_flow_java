package com.myflow.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.myflow.dto.CiDiagnosisDTO;
import com.myflow.entity.CiDiagnosisRecord;
import com.myflow.vo.CiDiagnosisVO;
import com.myflow.vo.PageVO;

import java.util.UUID;

public interface ICiDiagnosisService extends IService<CiDiagnosisRecord> {
    CiDiagnosisVO diagnose(CiDiagnosisDTO request);

    CiDiagnosisVO getDiagnosis(UUID id);

    PageVO<CiDiagnosisVO> queryPage(int limit, int offset, String jobUrl);
}
