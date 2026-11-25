package com.myflow.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.myflow.dto.ReviewRequestDTO;
import com.myflow.entity.ReviewRecord;
import com.myflow.vo.PageVO;
import com.myflow.vo.ReviewReportVO;

import java.util.UUID;

public interface IReviewService extends IService<ReviewRecord> {
    ReviewReportVO createReview(ReviewRequestDTO request);

    ReviewReportVO getReview(UUID id);

    PageVO<ReviewReportVO> queryPage(int limit, int offset);
}
