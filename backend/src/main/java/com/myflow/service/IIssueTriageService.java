package com.myflow.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.myflow.dto.IssueTriageDTO;
import com.myflow.entity.IssueTriageRecord;
import com.myflow.vo.IssueTriageVO;
import com.myflow.vo.PageVO;

import java.util.UUID;

public interface IIssueTriageService extends IService<IssueTriageRecord> {
    IssueTriageVO triage(IssueTriageDTO request);

    IssueTriageVO getTriage(UUID id);

    PageVO<IssueTriageVO> queryPage(int limit, int offset, String issueUrl);
}
