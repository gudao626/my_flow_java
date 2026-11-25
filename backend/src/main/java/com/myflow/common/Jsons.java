package com.myflow.common;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.myflow.exception.BusinessException;

public final class Jsons {
    public static final ObjectMapper MAPPER = new ObjectMapper();

    private Jsons() {}

    public static ObjectNode obj() {
        return MAPPER.createObjectNode();
    }

    public static ArrayNode arr() {
        return MAPPER.createArrayNode();
    }

    public static JsonNode parse(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (Exception e) {
            throw new BusinessException(502, "上游返回了无效 JSON。");
        }
    }

    public static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON serialization failed", e);
        }
    }

    public static ObjectNode error(String message) {
        return obj().put("error", message);
    }
}
