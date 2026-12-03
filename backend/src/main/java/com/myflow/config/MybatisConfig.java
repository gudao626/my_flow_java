package com.myflow.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;

import javax.sql.DataSource;

/** 保留原数据库文件与表结构，只替换访问方式，不删除或重建已有数据。 */
@Configuration
@MapperScan("com.myflow.mapper")
public class MybatisConfig {
    @Bean
    public DataSource dataSource(FlowConfig config) throws Exception {
        Path path = Path.of(config.database).toAbsolutePath().normalize();
        Files.createDirectories(path.getParent());

        SQLiteConfig settings = new SQLiteConfig();
        settings.setBusyTimeout(5000);
        settings.setJournalMode(SQLiteConfig.JournalMode.WAL);
        SQLiteDataSource dataSource = new SQLiteDataSource(settings);
        dataSource.setUrl("jdbc:sqlite:" + path);

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS executions (
    id TEXT PRIMARY KEY, source_url TEXT, finish_reason TEXT, payload TEXT NOT NULL
)
""");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS reviews (
    id TEXT PRIMARY KEY, source_url TEXT, finish_reason TEXT, payload TEXT NOT NULL
)
""");
            // 增量建表：原来的聊天执行记录、PR 报告不受影响。
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS ci_diagnoses (
    id TEXT PRIMARY KEY, source_url TEXT NOT NULL, head_sha TEXT,
    diagnosis_status TEXT NOT NULL, created_at TEXT NOT NULL, payload TEXT NOT NULL
)
""");
            statement.execute(
                    "CREATE INDEX IF NOT EXISTS idx_ci_diagnoses_source ON"
                            + " ci_diagnoses(source_url)");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS issue_triages (
    id TEXT PRIMARY KEY, source_url TEXT NOT NULL, triage_status TEXT NOT NULL,
    issue_updated_at TEXT, created_at TEXT NOT NULL, payload TEXT NOT NULL
)
""");
            statement.execute(
                    "CREATE INDEX IF NOT EXISTS idx_issue_triages_source ON"
                            + " issue_triages(source_url)");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS knowledge_documents (
    id TEXT PRIMARY KEY,title TEXT NOT NULL,source_ref TEXT NOT NULL,content_hash TEXT NOT NULL,
    content TEXT NOT NULL,created_at TEXT NOT NULL,chunk_count INTEGER NOT NULL
)
""");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS knowledge_chunks (
    id TEXT PRIMARY KEY,document_id TEXT NOT NULL,chunk_index INTEGER NOT NULL,
    start_line INTEGER NOT NULL,end_line INTEGER NOT NULL,content TEXT NOT NULL,
    UNIQUE(document_id,chunk_index)
)
""");
            // FTS5 保存的是本地分词后的索引；原文和来源在普通表中，检索时关联读取。
            statement.execute(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS knowledge_fts USING fts5(chunk_id"
                            + " UNINDEXED,search_terms,tokenize='unicode61')");
            // 一个来源只保存一个当前文档指针，不删除旧文档、片段或索引。
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS knowledge_sources (
    source_ref TEXT PRIMARY KEY,active_document_id TEXT NOT NULL
)
""");
            // 兼容升级前的数据：首次为每个来源选择最后插入的一版。
            // OR IGNORE 很重要：重启不能覆盖用户后来手工选择的历史版本。
            statement.execute(
                    """
INSERT OR IGNORE INTO knowledge_sources(source_ref,active_document_id)
SELECT d.source_ref,d.id FROM knowledge_documents d
WHERE d.rowid=(SELECT MAX(v.rowid) FROM knowledge_documents v WHERE v.source_ref=d.source_ref)
""");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS workflow_runs (
    id TEXT PRIMARY KEY,source_url TEXT NOT NULL,status TEXT NOT NULL,
    created_at TEXT NOT NULL,payload TEXT NOT NULL
)
""");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS repo_health_snapshots (
    id TEXT PRIMARY KEY,source_url TEXT NOT NULL,status TEXT NOT NULL,
    created_at TEXT NOT NULL,payload TEXT NOT NULL
)
""");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS action_drafts (
    id TEXT PRIMARY KEY,issue_url TEXT NOT NULL,body TEXT NOT NULL,
    status TEXT NOT NULL,created_at TEXT NOT NULL,updated_at TEXT NOT NULL,
    comment_url TEXT
)
""");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS project_memories (
    id TEXT PRIMARY KEY,repo_url TEXT NOT NULL,content TEXT NOT NULL,
    source_ref TEXT NOT NULL,status TEXT NOT NULL,created_at TEXT NOT NULL,
    decided_at TEXT
)
""");
            statement.execute(
                    "CREATE INDEX IF NOT EXISTS idx_project_memories_repo ON"
                            + " project_memories(repo_url,status)");
            // 只给批准过的记忆建索引；撤销时同步删索引，候选永远不参与 Agent 检索。
            statement.execute(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS project_memory_fts USING fts5(memory_id"
                            + " UNINDEXED,search_terms,tokenize='unicode61')");
            statement.execute(
                    """
CREATE TABLE IF NOT EXISTS weekly_reports (
    id TEXT PRIMARY KEY, repo_url TEXT NOT NULL, week_start TEXT NOT NULL,
    created_at TEXT NOT NULL, status TEXT NOT NULL, payload TEXT NOT NULL,
    knowledge_document_id TEXT
)
""");
            statement.execute(
                    "CREATE INDEX IF NOT EXISTS idx_weekly_reports_repo_week ON"
                        + " weekly_reports(repo_url,week_start)");
        }
        return dataSource;
    }
}
