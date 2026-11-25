package com.myflow.llm;

import com.fasterxml.jackson.databind.node.*;

/** 业务依赖接口，测试可使用假模型，不需要真实密钥或产生费用。 */
public interface ChatModel {
    ObjectNode complete(ArrayNode messages, ArrayNode tools, boolean disableTools);
}
