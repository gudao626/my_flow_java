package com.myflow.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.myflow.entity.ExecutionRecord;
import com.myflow.vo.ExecutionVO;
import com.myflow.vo.PageVO;

import java.util.UUID;

public interface IExecutionService extends IService<ExecutionRecord> {
    void saveExecution(ExecutionVO execution);

    ExecutionVO getExecution(UUID id);

    PageVO<ExecutionVO> queryPage(int limit, int offset, String finishReason);
}
