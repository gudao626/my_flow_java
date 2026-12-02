package com.myflow;

import com.myflow.exception.BusinessException;
import com.myflow.service.IProjectMemoryService;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

@SpringBootTest
class ProjectMemoryIntegrationTest {
    @Autowired IProjectMemoryService memories;
    private static final String KEY = "memory-approval-key-123";

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add(
                "myflow.database",
                () -> "target/test-data/memory-" + UUID.randomUUID() + ".sqlite3");
        registry.add("myflow.action-approval-key", () -> KEY);
    }

    @Test
    void pendingIsInvisibleApprovedIsRepoScopedAndRevokedIsRemoved() {
        String repo = "https://github.com/Owner/Example";
        var candidate =
                memories.propose(
                        repo, "CI 超时先检查 runner 容量。", "https://github.com/owner/example/issues/7");
        Assertions.assertEquals("pending", candidate.getStatus());
        Assertions.assertEquals("empty", memories.search(repo, "runner", 5).getStatus());
        Assertions.assertThrows(
                BusinessException.class, () -> memories.approve(candidate.getId(), "bad-key"));
        Assertions.assertEquals("approved", memories.approve(candidate.getId(), KEY).getStatus());
        Assertions.assertEquals(1, memories.search(repo, "runner", 5).getHits().size());
        Assertions.assertEquals(
                "empty", memories.search("https://github.com/other/repo", "runner", 5).getStatus());
        Assertions.assertEquals("revoked", memories.revoke(candidate.getId(), KEY).getStatus());
        Assertions.assertEquals("empty", memories.search(repo, "runner", 5).getStatus());
    }
}
