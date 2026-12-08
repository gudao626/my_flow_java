package com.myflow.service;

import com.myflow.dto.ChatRequestDTO;
import com.myflow.vo.ChatResponseVO;
import com.myflow.vo.SessionVO;
import com.myflow.vo.AgentRunStartVO;

/** 接口描述业务能力；实现类负责执行步骤。 */
public interface IChatService {
    ChatResponseVO chat(ChatRequestDTO request);

    SessionVO createSession();

    AgentRunStartVO startAsync(ChatRequestDTO request);
}
