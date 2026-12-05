package com.myflow.service.impl;

import com.myflow.common.Jsons;
import com.myflow.entity.RepoHealthRecord;
import com.myflow.exception.BusinessException;
import com.myflow.github.RepoHealthCollector;
import com.myflow.mapper.RepoHealthRecordMapper;
import com.myflow.service.IRepoHealthService;
import com.myflow.utils.PageUtils;
import com.myflow.vo.PageVO;
import com.myflow.vo.RepoHealthVO;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class RepoHealthServiceImpl implements IRepoHealthService {
    private final RepoHealthCollector collector;
    private final RepoHealthRecordMapper records;

    @Override
    public RepoHealthVO create(String repoUrl) {
        // 网络采集在事务外进行，数据库仅保存最终快照；保存失败仍返回采集结果。
        var report = collector.collect(repoUrl);
        report.setSnapshotId(UUID.randomUUID());
        report.setReportSaved(true);
        var row = new RepoHealthRecord();
        row.setId(report.getSnapshotId().toString());
        row.setSourceUrl(report.getRepoUrl());
        row.setStatus(report.getStatus());
        row.setCreatedAt(report.getCapturedAt());
        row.setPayload(Jsons.write(report));
        try {
            if (records.insert(row) != 1) throw new BusinessException(503, "仓库快照保存失败。");
        } catch (DataAccessException | BusinessException e) {
            report.setReportSaved(false);
            report.getWarnings().add("快照已生成但未保存，请下载本次 JSON；不要自动重新采集。");
            log.warn("Repo health save failed snapshotId={}", report.getSnapshotId());
        }
        return report;
    }

    @Override
    public RepoHealthVO get(UUID id) {
        var row = records.selectById(id.toString());
        if (row == null) throw new BusinessException(404, "仓库快照不存在。");
        return Jsons.MAPPER.convertValue(Jsons.parse(row.getPayload()), RepoHealthVO.class);
    }

    @Override
    @Transactional(readOnly = true)
    public PageVO<RepoHealthVO> list(int limit, int offset) {
        PageUtils.check(limit, offset);
        return new PageVO<>(
                records.selectCount(null),
                limit,
                offset,
                records.selectHistory(limit, offset).stream()
                        .map(
                                row ->
                                        Jsons.MAPPER.convertValue(
                                                Jsons.parse(row.getPayload()), RepoHealthVO.class))
                        .toList());
    }
}
