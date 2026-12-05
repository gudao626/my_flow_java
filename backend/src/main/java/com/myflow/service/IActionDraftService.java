package com.myflow.service;

import com.myflow.vo.ActionDraftVO;
import com.myflow.vo.PageVO;

public interface IActionDraftService {
    ActionDraftVO create(String issueUrl, String body);

    ActionDraftVO get(String id);

    PageVO<ActionDraftVO> list(int limit, int offset);

    ActionDraftVO confirm(String id, String approvalKey);

    ActionDraftVO cancel(String id);
}
