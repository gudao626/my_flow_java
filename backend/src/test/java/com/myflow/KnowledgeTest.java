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
        MysqlTestDatabase.register(registry);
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
    void rareTermAndShorterChunkBeatRepeatedCommonTerm() {
        String prefix = "rank" + UUID.randomUUID().toString().replace("-", "");
        String common = prefix + "common", rare = prefix + "rare";
        var longRequest = request((common + " ").repeat(30));
        longRequest.setSourceRef("rank-long-" + prefix);
        var longDocument = knowledge.importDocument(longRequest);
        var shortRequest = request(common + " " + rare);
        shortRequest.setSourceRef("rank-short-" + prefix);
        var shortDocument = knowledge.importDocument(shortRequest);

        var result = knowledge.search(common + " " + rare, 10);
        Assertions.assertEquals("mysql_bm25_local_hash_baseline_rrf_rerank", result.getEngine());
        Assertions.assertEquals(shortDocument.getDocumentId(), result.getHits().get(0).getDocumentId());
        Assertions.assertTrue(result.getHits().get(0).getRank() < 0);
        Assertions.assertTrue(result.getHits().stream()
                .anyMatch(hit -> hit.getDocumentId().equals(longDocument.getDocumentId())));
    }

    @Test
    void sameSourceInTwoRepositoriesKeepsIndependentVersionsAndSearch() {
        String term = "scope" + UUID.randomUUID().toString().replace("-", "");
        var first = request(term + " repository alpha");
        first.setSourceRef("docs/shared.md");
        first.setRepoUrl("https://github.com/Owner/Alpha/");
        var alpha = knowledge.importDocument(first);
        var second = request(term + " repository beta");
        second.setSourceRef(first.getSourceRef());
        second.setRepoUrl("https://github.com/owner/beta");
        var beta = knowledge.importDocument(second);

        Assertions.assertTrue(alpha.isActive());
        Assertions.assertTrue(beta.isActive());
        Assertions.assertEquals("https://github.com/owner/alpha", alpha.getRepoUrl());
        Assertions.assertEquals(alpha.getDocumentId(), knowledge.search(term, 5, first.getRepoUrl())
                .getHits().get(0).getDocumentId());
        Assertions.assertEquals(beta.getDocumentId(), knowledge.search(term, 5, second.getRepoUrl())
                .getHits().get(0).getDocumentId());
        Assertions.assertEquals("empty", knowledge.search(term, 5).getStatus());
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
    void schemaInitializationDoesNotOverrideManualChoice() throws Exception {
        var request = request("migrationfirst");
        request.setSourceRef("migration-" + UUID.randomUUID());
        var first = knowledge.importDocument(request);
        request.setContent("migrationsecond");
        var second = knowledge.importDocument(request);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        // 重复执行幂等建表，不应覆盖已选的当前版本。
        new com.myflow.config.MybatisConfig().initializeDatabase(dataSource).afterPropertiesSet();
        Assertions.assertTrue(
                knowledge.getDocument(UUID.fromString(second.getDocumentId())).isActive());
        knowledge.activateVersion(UUID.fromString(first.getDocumentId()));
        new com.myflow.config.MybatisConfig().initializeDatabase(dataSource).afterPropertiesSet();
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
    void failureAfterFirstIndexInsertRollsBackDocumentChunksAndTerms() {
        var previousRequest = request("previouscurrentversion");
        previousRequest.setSourceRef("rollback-source-" + UUID.randomUUID());
        var previous = knowledge.importDocument(previousRequest);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_terms", Long.class);
        jdbc.execute(
                "CREATE TRIGGER knowledge_test_abort BEFORE INSERT ON knowledge_chunks FOR EACH ROW "
                        + "BEGIN IF NEW.chunk_index=2 AND NEW.content LIKE '%rollbackmarker%' "
                        + "THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='simulate second chunk failure'; "
                        + "END IF; END");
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
                    before, jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_terms", Long.class));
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
