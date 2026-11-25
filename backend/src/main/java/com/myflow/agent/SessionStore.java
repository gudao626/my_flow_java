package com.myflow.agent;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.myflow.common.*;
import com.myflow.exception.BusinessException;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** 与原版一致：会话仅在内存中，重启丢失；运行历史另存 SQLite。 */
@Component
public class SessionStore {
    public static class Session {
        public final ArrayNode history = Jsons.arr();
    }

    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public synchronized UUID create() {
        if (sessions.size() >= 100) throw new BusinessException(503, "会话数量达到本地上限。");
        UUID id = UUID.randomUUID();
        sessions.put(id, new Session());
        return id;
    }

    public Session get(UUID id) {
        Session session = sessions.get(id);
        if (session == null) throw new BusinessException(404, "会话不存在。");
        return session;
    }
}
