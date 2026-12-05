package com.myflow.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.agent.ChatGraph;
import com.myflow.common.Jsons;
import com.myflow.dto.ReviewRequestDTO;
import com.myflow.entity.ReviewRecord;
import com.myflow.exception.BusinessException;
import com.myflow.exception.BusinessException.Kind;
import com.myflow.github.GitHubTools;
import com.myflow.mapper.ReviewRecordMapper;
import com.myflow.review.ReviewAnalyzer;
import com.myflow.review.ReviewCodeContextCollector;
import com.myflow.service.IReviewService;
import com.myflow.utils.PageUtils;
import com.myflow.vo.PageVO;
import com.myflow.vo.ReviewReportVO;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewServiceImpl extends ServiceImpl<ReviewRecordMapper, ReviewRecord>
        implements IReviewService {
    private final GitHubTools githubTools;
    private final ReviewAnalyzer reviewAnalyzer;
    private final ReviewCodeContextCollector codeContextCollector;

    @Override
    public ReviewReportVO createReview(ReviewRequestDTO request) {
        long started = System.nanoTime();
        ObjectNode context = githubTools.reviewContext(request.getPrUrl());
        if ("stale".equals(context.path("status").asText())) {
            throw new BusinessException(409, Kind.PR_VERSION_CHANGED, "查询期间 PR 已更新，请重新审查。");
        }
        if (!"ready".equals(context.path("status").asText())) {
            int upstream = context.path("http_status").asInt(0);
            // GitHubTools 把上游错误转换为 unavailable；保留类型，供工作流安全归因。
            Kind kind =
                    upstream == 401 || upstream == 403
                            ? Kind.GITHUB_ACCESS_DENIED
                            : Kind.GITHUB_EVIDENCE_UNAVAILABLE;
            throw new BusinessException(502, kind, "GitHub 审查证据不可用。");
        }

        // 模型/GitHub 网络请求发生在数据库事务外，不长期占用数据库连接。
        codeContextCollector.enrich(context);
        ReviewAnalyzer.Analysis analysis = reviewAnalyzer.analyze(context);
        ReviewReportVO report = buildReport(context, analysis, started);
        saveReport(report);
        return report;
    }

    private ReviewReportVO buildReport(
            ObjectNode context, ReviewAnalyzer.Analysis analysis, long started) {
        ReviewReportVO report = new ReviewReportVO();
        report.setReviewId(UUID.randomUUID());
        report.setCreatedAt(Instant.now().toString());
        report.setSourceUrl(context.path("source_url").asText());
        report.setHeadSha(context.path("head_sha").asText());
        report.setBaseSha(context.path("base_sha").asText());
        report.setCiAssessment(context.path("ci_assessment").asText());
        report.setCodeContextStatus(context.path("code_context").path("status").asText("not_attempted"));
        for (JsonNode row : context.path("code_context").path("items")) {
            var reference = new ReviewReportVO.CodeReference();
            reference.setFilename(row.path("filename").asText());
            reference.setSourceUrl(row.path("source_url").asText());
            reference.setStartLine(row.path("start_line").asInt());
            reference.setEndLine(row.path("end_line").asInt());
            report.getCodeReferences().add(reference);
        }
        report.setSummary(analysis.getReview().getSummary());
        report.setModelCalls(analysis.getModelCalls());
        report.setDurationMs(ChatGraph.elapsed(started));
        // 模型条目已通过字段和代码引用校验，与页面共用类型，无需 BeanUtils 复制。
        report.getFindings().addAll(analysis.getReview().getFindings());
        report.getLimitations().add("版本仅进行查询前后核验，不是原子快照；报告不判断是否可以合并。");
        report.getLimitations().add("仅审查返回差异，未读取完整仓库、运行代码或证明问题一定存在。");
        if ("partial".equals(report.getCodeContextStatus()) || "unavailable".equals(report.getCodeContextStatus()))
            report.getLimitations().add("部分改动文件的周边代码不可用；不能将缺失上下文视为不存在问题。");
        report.getLimitations().add("周边代码仅辅助理解；问题的 evidence 仍须来自本次 PR patch 原文。");
        if (!"available".equals(context.path("files").path("status").asText())) {
            report.getLimitations().add("文件列表为空或不完整。");
        }
        for (JsonNode file : context.path("files").path("items")) {
            if (!"provided".equals(file.path("patch_status").asText())) {
                report.getLimitations().add("部分文件差异缺失或被截断。");
                break;
            }
        }
        if (!"available".equals(context.path("check_runs").path("status").asText())) {
            report.getLimitations().add("CI 记录为空、不完整或不可用。");
        }
        return report;
    }

    private void saveReport(ReviewReportVO report) {
        report.setReportSaved(true);
        ReviewRecord record = new ReviewRecord();
        record.setId(report.getReviewId().toString());
        record.setSourceUrl(report.getSourceUrl());
        record.setPayload(Jsons.write(report));
        try {
            if (!save(record)) {
                throw new BusinessException(503, "报告保存失败。");
            }
        } catch (DataAccessException | BusinessException exception) {
            report.setReportSaved(false);
            report.getWarnings().add("报告已生成，但保存失败；请下载 JSON 留存，不必重新调用模型。");
            log.warn("Review save failed reviewId={}", report.getReviewId());
        }
    }

    @Override
    public ReviewReportVO getReview(UUID id) {
        ReviewRecord record = getById(id.toString());
        if (record == null) {
            throw new BusinessException(404, "审查报告不存在。");
        }
        return toVO(record);
    }

    @Override
    @Transactional(readOnly = true)
    public PageVO<ReviewReportVO> queryPage(int limit, int offset) {
        PageUtils.check(limit, offset);
        long total = baseMapper.selectCount(Wrappers.<ReviewRecord>lambdaQuery());
        List<ReviewReportVO> items =
                baseMapper.selectHistory(limit, offset).stream().map(this::toVO).toList();
        return new PageVO<>(total, limit, offset, items);
    }

    private ReviewReportVO toVO(ReviewRecord record) {
        return Jsons.MAPPER.convertValue(Jsons.parse(record.getPayload()), ReviewReportVO.class);
    }
}
