package com.myflow.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.agent.ToolRegistry;
import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;
import com.myflow.vo.McpCallResultVO;
import com.myflow.vo.McpToolDescriptorVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * MCP 风格的本地工具运行时。
 *
 * 它复用已有 ToolRegistry，因此 ChatGraph 和外部 tools/call 走同一套参数校验、仓库范围
 * 注入和安全边界；本阶段提供 HTTP adapter，不冒充完整的远程 stdio MCP server。
 */
@Service
@RequiredArgsConstructor
public class McpRuntimeService {
    private final ToolRegistry tools;

    public List<McpToolDescriptorVO> listTools() {
        List<McpToolDescriptorVO> result = new ArrayList<>();
        for (JsonNode definition : tools.definitions()) {
            JsonNode function = definition.path("function");
            var item = new McpToolDescriptorVO();
            item.setName(function.path("name").asText());
            item.setDescription(function.path("description").asText());
            item.setInputSchema(function.path("parameters").deepCopy());
            result.add(item);
        }
        return result;
    }

    public McpCallResultVO call(String name, JsonNode arguments, String repoUrl) {
        if (name == null || name.isBlank() || !tools.known(name))
            throw new BusinessException(422, "MCP 工具不存在或未注册。");
        if (arguments == null || !arguments.isObject())
            throw new BusinessException(422, "MCP arguments 必须是 JSON 对象。");
        long started = System.nanoTime();
        try {
            var function = Jsons.obj().put("name", name);
            function.put("arguments", Jsons.write(arguments));
            var call = Jsons.obj().put("type", "function");
            call.set("function", function);
            String raw = tools.execute(call, repoUrl);
            var result = new McpCallResultVO();
            result.setToolName(name);
            result.setStatus("completed");
            result.setDurationMs(elapsed(started));
            try {
                result.setContent(Jsons.parse(raw));
            } catch (RuntimeException ignored) {
                result.setContent(Jsons.obj().put("text", raw));
            }
            return result;
        } catch (RuntimeException exception) {
            var result = new McpCallResultVO();
            result.setToolName(name);
            result.setStatus("failed");
            result.setDurationMs(elapsed(started));
            result.setErrorKind(exception instanceof BusinessException
                    ? "business_error" : exception.getClass().getSimpleName());
            return result;
        }
    }

    private static long elapsed(long started) {
        return Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
    }
}
