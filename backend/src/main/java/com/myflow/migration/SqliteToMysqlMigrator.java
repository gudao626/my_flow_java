package com.myflow.migration;

import com.myflow.utils.KnowledgeText;
import org.sqlite.SQLiteConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 一次性迁移命令。只接受空 MySQL 库；全部普通记录和重建的词项索引在一个事务里提交。 */
public final class SqliteToMysqlMigrator {
    private static final Map<String, String> TABLES = new LinkedHashMap<>();

    static {
        TABLES.put("executions", "id,source_url,finish_reason,payload");
        TABLES.put("reviews", "id,source_url,finish_reason,payload");
        TABLES.put("ci_diagnoses", "id,source_url,head_sha,diagnosis_status,created_at,payload");
        TABLES.put("issue_triages", "id,source_url,triage_status,issue_updated_at,created_at,payload");
        TABLES.put("knowledge_documents", "id,title,source_ref,content_hash,content,created_at,chunk_count");
        TABLES.put("knowledge_chunks", "id,document_id,chunk_index,start_line,end_line,content");
        TABLES.put("knowledge_sources", "source_ref,active_document_id");
        TABLES.put("workflow_runs", "id,source_url,status,created_at,payload");
        TABLES.put("repo_health_snapshots", "id,source_url,status,created_at,payload");
        TABLES.put("action_drafts", "id,issue_url,body,status,created_at,updated_at,comment_url");
        TABLES.put("project_memories", "id,repo_url,content,source_ref,status,created_at,decided_at");
        TABLES.put("weekly_reports", "id,repo_url,week_start,created_at,status,payload,knowledge_document_id");
        TABLES.put("weekly_report_schedule", "repo_url,week_start,status,started_at,finished_at,report_id");
    }

    private SqliteToMysqlMigrator() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("用法：SqliteToMysqlMigrator <旧SQLite文件>");
        Path source = Path.of(args[0]).toAbsolutePath().normalize();
        if (!Files.isRegularFile(source)) throw new IllegalArgumentException("找不到旧SQLite文件：" + source);
        String host = env("MYSQL_HOST", "127.0.0.1");
        String port = env("MYSQL_PORT", "3306");
        String database = env("MYSQL_DATABASE", "myflow");
        // 数据库名只允许安全字符，避免命令误连其他目标；密码始终从环境变量读取。
        if (!database.matches("[A-Za-z0-9_]+") || !port.matches("[0-9]+"))
            throw new IllegalArgumentException("MYSQL_DATABASE 或 MYSQL_PORT 格式不正确");
        String url = "jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true";
        SQLiteConfig sourceConfig = new SQLiteConfig();
        sourceConfig.setReadOnly(true);
        try (Connection sqlite = sourceConfig.createConnection("jdbc:sqlite:" + source);
             Connection mysql = DriverManager.getConnection(url, env("MYSQL_USER", "root"), env("MYSQL_PASSWORD", ""))) {
            mysql.setAutoCommit(false);
            try {
                requireEmpty(mysql);
                for (var entry : TABLES.entrySet()) {
                    if (!exists(sqlite, entry.getKey())) continue; // 旧版本可能没有定时调度表。
                    int count = copy(sqlite, mysql, entry.getKey(), entry.getValue());
                    System.out.println(entry.getKey() + ": " + count);
                }
                int knowledge = rebuildTerms(mysql, "knowledge_chunks", "id", "content", "knowledge_terms", "chunk_id", null);
                int memories = rebuildTerms(mysql, "project_memories", "id", "content", "project_memory_terms", "memory_id", "approved");
                System.out.println("knowledge_terms: " + knowledge + "; project_memory_terms: " + memories);
                mysql.commit();
                System.out.println("MySQL 迁移已提交。原 SQLite 文件保持不变。");
            } catch (Exception error) {
                mysql.rollback();
                throw error;
            }
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null ? fallback : value;
    }

    private static boolean exists(Connection connection, String table) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?")) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) { result.next(); return result.getInt(1) == 1; }
        }
    }

    private static void requireEmpty(Connection mysql) throws SQLException {
        for (String table : TABLES.keySet()) {
            try (Statement statement = mysql.createStatement(); ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
                result.next();
                if (result.getLong(1) != 0) throw new IllegalStateException("目标表已有数据，停止迁移：" + table);
            }
        }
        for (String table : List.of("knowledge_terms", "project_memory_terms")) {
            try (Statement statement = mysql.createStatement(); ResultSet result = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
                result.next();
                if (result.getLong(1) != 0) throw new IllegalStateException("目标索引已有数据，停止迁移：" + table);
            }
        }
    }

    private static int copy(Connection sqlite, Connection mysql, String table, String columns) throws SQLException {
        boolean ordered = !table.equals("knowledge_sources") && !table.equals("weekly_report_schedule");
        String allColumns = ordered ? "seq," + columns : columns;
        int length = allColumns.split(",").length;
        String placeholders = String.join(",", java.util.Collections.nCopies(length, "?"));
        String select = "SELECT " + (ordered ? "rowid AS seq," : "") + columns + " FROM " + table;
        String insert = "INSERT INTO " + table + "(" + allColumns + ") VALUES(" + placeholders + ")";
        int count = 0;
        try (Statement read = sqlite.createStatement(); ResultSet rows = read.executeQuery(select);
             PreparedStatement write = mysql.prepareStatement(insert)) {
            while (rows.next()) {
                for (int i = 1; i <= length; i++) write.setObject(i, rows.getObject(i));
                write.addBatch();
                count++;
                if (count % 500 == 0) write.executeBatch();
            }
            write.executeBatch();
        }
        try (Statement verify = mysql.createStatement(); ResultSet result = verify.executeQuery("SELECT COUNT(*) FROM " + table)) {
            result.next();
            if (result.getInt(1) != count) throw new IllegalStateException("迁移条数不一致：" + table);
        }
        return count;
    }

    private static int rebuildTerms(Connection mysql, String sourceTable, String idColumn, String contentColumn,
                                    String indexTable, String referenceColumn, String status) throws SQLException {
        String select = "SELECT " + idColumn + "," + contentColumn + " FROM " + sourceTable
                + (status == null ? "" : " WHERE status='" + status + "'");
        String insert = "INSERT INTO " + indexTable + "(term," + referenceColumn + ",frequency) VALUES(?,?,?)";
        int count = 0;
        try (Statement read = mysql.createStatement(); ResultSet rows = read.executeQuery(select);
             PreparedStatement write = mysql.prepareStatement(insert)) {
            while (rows.next()) {
                for (var term : KnowledgeText.frequencies(KnowledgeText.terms(rows.getString(2))).entrySet()) {
                    write.setString(1, term.getKey());
                    write.setString(2, rows.getString(1));
                    write.setInt(3, term.getValue());
                    write.addBatch();
                    count++;
                    if (count % 500 == 0) write.executeBatch();
                }
            }
            write.executeBatch();
        }
        return count;
    }
}
