package com.myflow;

import com.myflow.dto.KnowledgeImportDTO;
import com.myflow.exception.BusinessException;
import com.myflow.service.IKnowledgeService;
import com.myflow.utils.KnowledgeText;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.UUID;

import javax.sql.DataSource;

@SpringBootTest
class KnowledgeTest {
    @Autowired IKnowledgeService knowledge;
    @Autowired DataSource dataSource;
    @Autowired com.myflow.config.FlowConfig config;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String path = "target/test-data/knowledge-" + UUID.randomUUID() + ".sqlite3";
        registry.add("myflow.database", () -> path);
        registry.add("myflow.llm-api-key", () -> "private-test-key");
    }

    static KnowledgeImportDTO request(String content) {
        var request = new KnowledgeImportDTO();
        request.setTitle("开发说明 " + UUID.randomUUID());
        request.setSourceRef("docs/dev.md");
        request.setContent(content);
        return request;
    }

    @Test
    void chineseAndEnglishRetrieveStoredOriginalWithCitation() {
        var document =
                knowledge.importDocument(
                        request("# 启动后端\nquartzbootstrap 启动后端使用 start-backend.ps1。\n"));
        var hits = knowledge.search("quartzbootstrap", 5).getHits();
        Assertions.assertEquals(1, hits.size());
        var hit = hits.get(0);
        Assertions.assertEquals(document.getDocumentId(), hit.getDocumentId());
        Assertions.assertEquals(document.getContent(), hit.getContent());
        Assertions.assertEquals(document.getContentHash(), hit.getContentHash());
        Assertions.assertEquals("K:" + document.getDocumentId() + ":1", hit.getCitationId());
        Assertions.assertTrue(
                knowledge.search("启动后端", 10).getHits().stream()
                        .anyMatch(item -> item.getDocumentId().equals(document.getDocumentId())));
        Assertions.assertEquals(
                document.getContent(),
                knowledge.getDocument(UUID.fromString(document.getDocumentId())).getContent());
    }

    @Test
    void duplicateImportReusesDocumentButChangedContentCreatesVersion() {
        var request = request("versionalpha");
        var first = knowledge.importDocument(request);
        var again = knowledge.importDocument(request);
        Assertions.assertTrue(again.isAlreadyExists());
        Assertions.assertEquals(first.getDocumentId(), again.getDocumentId());
        request.setContent("versionbeta");
        var changed = knowledge.importDocument(request);
        Assertions.assertNotEquals(first.getDocumentId(), changed.getDocumentId());
        Assertions.assertNotEquals(first.getContentHash(), changed.getContentHash());
        Assertions.assertEquals(
                "versionalpha",
                knowledge.getDocument(UUID.fromString(first.getDocumentId())).getContent());
        Assertions.assertFalse(
                knowledge.getDocument(UUID.fromString(first.getDocumentId())).isActive());
        Assertions.assertTrue(changed.isActive());
        Assertions.assertEquals("empty", knowledge.search("versionalpha", 5).getStatus());
        // 重复导入旧版不会隐式回滚当前版本。
        request.setContent("versionalpha");
        var oldDuplicate = knowledge.importDocument(request);
        Assertions.assertTrue(oldDuplicate.isAlreadyExists());
        Assertions.assertFalse(oldDuplicate.isActive());
        Assertions.assertTrue(
                knowledge.getDocument(UUID.fromString(changed.getDocumentId())).isActive());
    }

    @Test
    void switchingToHistoryChangesSearchButKeepsBothVersionsReadable() {
        var request = request("historyswitchalpha");
        request.setSourceRef("history-switch-" + UUID.randomUUID());
        var first = knowledge.importDocument(request);
        request.setContent("historyswitchbeta");
        var second = knowledge.importDocument(request);
        knowledge.activateVersion(UUID.fromString(first.getDocumentId()));
        Assertions.assertEquals("matched", knowledge.search("historyswitchalpha", 5).getStatus());
        Assertions.assertEquals("empty", knowledge.search("historyswitchbeta", 5).getStatus());
        Assertions.assertFalse(
                knowledge.getDocument(UUID.fromString(second.getDocumentId())).isActive());
        Assertions.assertEquals(
                "historyswitchbeta",
                knowledge.getDocument(UUID.fromString(second.getDocumentId())).getContent());
        Assertions.assertTrue(
                knowledge.activateVersion(UUID.fromString(first.getDocumentId())).isActive());
        Assertions.assertThrows(
                BusinessException.class, () -> knowledge.activateVersion(UUID.randomUUID()));
    }

    @Test
    void startupBackfillChoosesLatestButDoesNotOverrideManualChoice() throws Exception {
        var request = request("migrationfirst");
        request.setSourceRef("migration-" + UUID.randomUUID());
        var first = knowledge.importDocument(request);
        request.setContent("migrationsecond");
        var second = knowledge.importDocument(request);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM knowledge_sources WHERE source_ref=?", request.getSourceRef());
        // 模拟升级时旧文档存在，但没有对应的当前版本指针。
        new com.myflow.config.MybatisConfig().dataSource(config);
        Assertions.assertTrue(
                knowledge.getDocument(UUID.fromString(second.getDocumentId())).isActive());
        knowledge.activateVersion(UUID.fromString(first.getDocumentId()));
        new com.myflow.config.MybatisConfig().dataSource(config);
        Assertions.assertTrue(
                knowledge.getDocument(UUID.fromString(first.getDocumentId())).isActive());
        Assertions.assertFalse(
                knowledge.getDocument(UUID.fromString(second.getDocumentId())).isActive());
    }

    @Test
    void concurrentSwitchesKeepExactlyOnePointerForSource() throws Exception {
        var request = request("concurrentfirst");
        request.setSourceRef("concurrent-" + UUID.randomUUID());
        var first = knowledge.importDocument(request);
        request.setContent("concurrentsecond");
        var second = knowledge.importDocument(request);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var a =
                    executor.submit(
                            () -> {
                                start.await();
                                return knowledge.activateVersion(
                                        UUID.fromString(first.getDocumentId()));
                            });
            var b =
                    executor.submit(
                            () -> {
                                start.await();
                                return knowledge.activateVersion(
                                        UUID.fromString(second.getDocumentId()));
                            });
            start.countDown();
            Assertions.assertTrue(a.get(15, java.util.concurrent.TimeUnit.SECONDS).isActive());
            Assertions.assertTrue(b.get(15, java.util.concurrent.TimeUnit.SECONDS).isActive());
            int count =
                    (knowledge.getDocument(UUID.fromString(first.getDocumentId())).isActive()
                                    ? 1
                                    : 0)
                            + (knowledge
                                            .getDocument(UUID.fromString(second.getDocumentId()))
                                            .isActive()
                                    ? 1
                                    : 0);
            Assertions.assertEquals(1, count);
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            Assertions.assertEquals(
                    1,
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM knowledge_sources WHERE source_ref=?",
                            Integer.class,
                            request.getSourceRef()));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void splittingKeepsExactTextOverlapAndLineNumbers() {
        String text =
                "第一行\n"
                        + java.util.stream.IntStream.range(0, 600)
                                .mapToObj(i -> "第" + i + "行 😀abc中文\n")
                                .collect(java.util.stream.Collectors.joining());
        var chunks = KnowledgeText.split("doc", text);
        Assertions.assertTrue(chunks.size() > 1);
        Assertions.assertEquals(1, chunks.get(0).getStartLine());
        int position = 0;
        for (int i = 0; i < chunks.size(); i++) {
            var chunk = chunks.get(i);
            Assertions.assertTrue(text.contains(chunk.getContent()));
            Assertions.assertTrue(chunk.getContent().length() <= KnowledgeText.CHUNK_SIZE);
            Assertions.assertFalse(Character.isLowSurrogate(chunk.getContent().charAt(0)));
            Assertions.assertFalse(
                    Character.isHighSurrogate(
                            chunk.getContent().charAt(chunk.getContent().length() - 1)));
            int start = text.indexOf(chunk.getContent(), position);
            Assertions.assertEquals(
                    1 + text.substring(0, start).chars().filter(value -> value == '\n').count(),
                    chunk.getStartLine());
            if (i > 0) {
                String previous = chunks.get(i - 1).getContent();
                Assertions.assertTrue(
                        previous.endsWith(chunk.getContent().substring(0, KnowledgeText.OVERLAP))
                                || previous.endsWith(
                                        chunk.getContent()
                                                .substring(0, KnowledgeText.OVERLAP + 1)));
            }
            position = start + 1;
        }
    }

    @Test
    void queryOperatorsAreTreatedAsWordsAndLimitsAreChecked() {
        Assertions.assertThrows(BusinessException.class, () -> knowledge.search("***", 5));
        Assertions.assertThrows(BusinessException.class, () -> knowledge.search("hello", 11));
        Assertions.assertThrows(BusinessException.class, () -> knowledge.queryPage(51, 0));
        Assertions.assertThrows(
                BusinessException.class, () -> knowledge.getDocument(UUID.randomUUID()));
        Assertions.assertEquals("empty", knowledge.search("unfindablezzzzzz", 5).getStatus());
        Assertions.assertNotNull(knowledge.search("\" OR * NEAR(foo) ' ; --", 5));
    }

    @Test
    void sanitizesBeforeIndexingAndNormalizesNewlines() {
        var document =
                knowledge.importDocument(request("token private-test-key\r\nnormalizedline"));
        Assertions.assertFalse(document.getContent().contains("private-test-key"));
        Assertions.assertTrue(document.getContent().contains("[REDACTED]\n"));
        Assertions.assertTrue(
                knowledge.search("normalizedline", 5).getHits().stream()
                        .allMatch(hit -> !hit.getContent().contains("private-test-key")));
    }

    @Test
    void failureAfterFirstIndexInsertRollsBackDocumentChunksAndFts() {
        var previousRequest = request("previouscurrentversion");
        previousRequest.setSourceRef("rollback-source-" + UUID.randomUUID());
        var previous = knowledge.importDocument(previousRequest);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_fts", Long.class);
        jdbc.execute(
                "CREATE TRIGGER knowledge_test_abort BEFORE INSERT ON knowledge_chunks "
                        + "WHEN NEW.chunk_index=2 AND NEW.content LIKE '%rollbackmarker%' "
                        + "BEGIN SELECT RAISE(ABORT,'simulate second chunk failure'); END");
        var request = request("rollbackmarker ".repeat(200));
        request.setSourceRef(previousRequest.getSourceRef());
        try {
            Assertions.assertThrows(
                    RuntimeException.class, () -> knowledge.importDocument(request));
            Assertions.assertEquals(
                    0,
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM knowledge_documents WHERE title=?",
                            Integer.class,
                            request.getTitle()));
            Assertions.assertEquals(
                    before, jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_fts", Long.class));
            Assertions.assertTrue(
                    knowledge.getDocument(UUID.fromString(previous.getDocumentId())).isActive());
            Assertions.assertEquals(
                    0,
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM knowledge_chunks WHERE content LIKE"
                                    + " '%rollbackmarker%'",
                            Integer.class));
        } finally {
            jdbc.execute("DROP TRIGGER knowledge_test_abort");
        }
    }
}
