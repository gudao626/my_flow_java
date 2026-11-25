package com.myflow.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.myflow.common.Jsons;
import com.myflow.entity.ExecutionRecord;
import com.myflow.exception.BusinessException;
import com.myflow.mapper.ExecutionRecordMapper;
import com.myflow.service.IExecutionService;
import com.myflow.utils.PageUtils;
import com.myflow.vo.ExecutionVO;
import com.myflow.vo.PageVO;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class ExecutionServiceImpl extends ServiceImpl<ExecutionRecordMapper, ExecutionRecord>
        implements IExecutionService {

    @Override
    public void saveExecution(ExecutionVO execution) {
        ExecutionRecord record = new ExecutionRecord();
        record.setId(execution.getTraceId().toString());
        record.setFinishReason(execution.getFinishReason());
        record.setPayload(Jsons.write(execution));
        // save 是 ServiceImpl 继承的方法，最终调用 Mapper.insert。
        if (!save(record)) {
            throw new BusinessException(503, "执行摘要保存失败。");
        }
    }

    @Override
    public ExecutionVO getExecution(UUID id) {
        ExecutionRecord record = getById(id.toString());
        if (record == null) {
            throw new BusinessException(404, "执行记录不存在。");
        }
        return toVO(record);
    }

    @Override
    @Transactional(readOnly = true)
    public PageVO<ExecutionVO> queryPage(int limit, int offset, String finishReason) {
        PageUtils.check(limit, offset);
        if (finishReason != null
                && !Set.of("completed", "tool_budget_exhausted").contains(finishReason)) {
            throw new BusinessException(422, "结束原因参数无效。");
        }
        // LambdaQueryWrapper 引用 Java 属性，不手写可由用户控制的 SQL 字段。
        long total =
                baseMapper.selectCount(
                        Wrappers.<ExecutionRecord>lambdaQuery()
                                .eq(
                                        finishReason != null,
                                        ExecutionRecord::getFinishReason,
                                        finishReason));
        List<ExecutionVO> items =
                baseMapper.selectHistory(limit, offset, finishReason).stream()
                        .map(this::toVO)
                        .toList();
        return new PageVO<>(total, limit, offset, items);
    }

    private ExecutionVO toVO(ExecutionRecord record) {
        return Jsons.MAPPER.convertValue(Jsons.parse(record.getPayload()), ExecutionVO.class);
    }
}
