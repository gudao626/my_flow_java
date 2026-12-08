package com.myflow;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.myflow.agent.ContextBudgeter;
import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ContextBudgeterTest {
    @Test
    void dropsOldestHistoryPairButKeepsCurrentQuestion() {
        ArrayNode messages = Jsons.arr();
        messages.add(Jsons.obj().put("role", "system").put("content", "rules"));
        messages.add(Jsons.obj().put("role", "user").put("content", "old-" + "x".repeat(20000)));
        messages.add(
                Jsons.obj().put("role", "assistant").put("content", "old-" + "y".repeat(20000)));
        messages.add(Jsons.obj().put("role", "user").put("content", "current question"));

        var result = ContextBudgeter.prepare(messages, 2);

        Assertions.assertEquals(2, result.historyMessagesDropped());
        Assertions.assertEquals(0, result.historyMessagesRemaining());
        Assertions.assertEquals(2, messages.size());
        Assertions.assertEquals("current question", messages.get(1).path("content").asText());
        Assertions.assertTrue(result.modelInputChars() <= ContextBudgeter.MAX_MESSAGE_CHARS);
    }

    @Test
    void truncatesToolBodyWithExplicitEvidenceWarningAndKeepsCallId() {
        ArrayNode messages = Jsons.arr();
        messages.add(Jsons.obj().put("role", "system").put("content", "rules"));
        messages.add(Jsons.obj().put("role", "user").put("content", "review PR"));
        messages.add(
                Jsons.obj()
                        .put("role", "tool")
                        .put("tool_call_id", "call-1")
                        .put("content", "a".repeat(6000)));

        var result = ContextBudgeter.prepare(messages, 0);
        var tool = messages.get(2);
        var preview = Jsons.parse(tool.path("content").asText());

        Assertions.assertEquals(1, result.toolResultsTruncated());
        Assertions.assertEquals("call-1", tool.path("tool_call_id").asText());
        Assertions.assertTrue(preview.path("context_truncated").asBoolean());
        Assertions.assertEquals(6000, preview.path("original_chars").asInt());
        Assertions.assertEquals(4000, preview.path("preview").asText().length());
        Assertions.assertTrue(
                preview.path("warning").asText().contains("not treat this as complete"));
    }

    @Test
    void rejectsUnshrinkableCurrentQuestionBeforeModelCall() {
        ArrayNode messages = Jsons.arr();
        messages.add(Jsons.obj().put("role", "system").put("content", "rules"));
        messages.add(Jsons.obj().put("role", "user").put("content", "x".repeat(33000)));

        var error =
                Assertions.assertThrows(
                        BusinessException.class, () -> ContextBudgeter.prepare(messages, 0));

        Assertions.assertEquals(422, error.getStatus());
    }
}
