package com.myflow;

import org.springframework.test.context.DynamicPropertyRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 每个集成测试类独占临时 MySQL 库，避免误改真实的 myflow 业务数据。 */
final class MysqlTestDatabase {
    private static final List<String> DATABASES = new ArrayList<>();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            for (String database : DATABASES) {
                try (var connection = DriverManager.getConnection(serverUrl(), user(), password());
                     var statement = connection.createStatement()) {
                    statement.execute("DROP DATABASE IF EXISTS " + database);
                } catch (Exception ignored) { /* 清理失败不掩盖测试结果。 */ }
            }
        }));
    }

    private MysqlTestDatabase() {}

    static void register(DynamicPropertyRegistry registry) {
        String database = "myflow_test_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = DriverManager.getConnection(serverUrl(), user(), password());
             var statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + database + " CHARACTER SET utf8mb4 COLLATE utf8mb4_bin");
        } catch (Exception error) {
            throw new IllegalStateException("无法创建隔离的 MySQL 测试库", error);
        }
        DATABASES.add(database);
        registry.add("spring.datasource.url", () -> serverUrl().replace("/?", "/" + database + "?"));
        registry.add("spring.datasource.username", MysqlTestDatabase::user);
        registry.add("spring.datasource.password", MysqlTestDatabase::password);
    }

    private static String serverUrl() {
        return "jdbc:mysql://" + value("MYSQL_HOST", "127.0.0.1") + ":" + value("MYSQL_PORT", "3306")
                + "/?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true";
    }

    private static String user() { return value("MYSQL_USER", "root"); }
    private static String password() { return value("MYSQL_PASSWORD", ""); }

    private static String value(String key, String fallback) {
        String process = System.getenv(key);
        if (process != null) return process;
        for (Path path : List.of(Path.of(".env"), Path.of("..", ".env"))) {
            if (!Files.isRegularFile(path)) continue;
            try {
                for (String line : Files.readAllLines(path)) {
                    if (line.startsWith(key + "=")) return line.substring(key.length() + 1);
                }
            } catch (Exception error) { throw new IllegalStateException("无法读取本地测试配置", error); }
        }
        return fallback;
    }
}
