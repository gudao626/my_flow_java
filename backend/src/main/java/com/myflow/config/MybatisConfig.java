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
        }
        return dataSource;
    }
}
