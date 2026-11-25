package com.myflow.agent;

import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Map;

/** 每次请求有独立状态；不把运行中的 messages、计数器放在单例 Service 字段。 */
public class AgentState extends org.bsc.langgraph4j.state.AgentState {
    public AgentState(Map<String, Object> data) {
        super(data);
    }

    public ObjectNode context() {
        return this.<ObjectNode>value("context").orElseThrow().deepCopy();
    }
}
