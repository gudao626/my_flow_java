package com.myflow.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** 应用数据源由 Spring Boot 的 MySQL 配置创建；这里只初始化可重复执行的表结构。 */
@Configuration
@MapperScan("com.myflow.mapper")
public class MybatisConfig {
    @Bean
    public InitializingBean initializeDatabase(DataSource dataSource) {
        return () -> {
            new ResourceDatabasePopulator(new ClassPathResource("schema-mysql.sql"))
                    .execute(dataSource);
            upgradeKnowledgeScope(dataSource);
        };
    }

    private void upgradeKnowledgeScope(DataSource dataSource) throws SQLException {
        // 旧 MySQL 库已有真实资料：增量加列，默认空字符串表示“未归属仓库”。
        // DDL 不能依靠普通业务事务回滚，因此每一步先查元数据，重启可继续完成升级。
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            if (!hasColumn(connection, "knowledge_documents", "repo_url"))
                statement.execute("ALTER TABLE knowledge_documents ADD COLUMN repo_url VARCHAR(300) NOT NULL DEFAULT ''");
            if (!hasColumn(connection, "knowledge_sources", "repo_url"))
                statement.execute("ALTER TABLE knowledge_sources ADD COLUMN repo_url VARCHAR(300) NOT NULL DEFAULT ''");
            if (!hasColumn(connection, "knowledge_chunks", "embedding_json"))
                statement.execute("ALTER TABLE knowledge_chunks ADD COLUMN embedding_json LONGTEXT NULL");
            if (!hasIndex(connection, "knowledge_documents", "idx_knowledge_repo_source"))
                statement.execute("CREATE INDEX idx_knowledge_repo_source ON knowledge_documents(repo_url,source_ref)");
            if (!hasCompositeSourceKey(connection))
                statement.execute("ALTER TABLE knowledge_sources DROP PRIMARY KEY, ADD PRIMARY KEY(repo_url,source_ref)");
        }
    }

    private boolean hasColumn(Connection connection, String table, String column) throws SQLException {
        try (ResultSet columns = connection.getMetaData().getColumns(connection.getCatalog(), null, table, column)) {
            return columns.next();
        }
    }

    private boolean hasIndex(Connection connection, String table, String index) throws SQLException {
        try (ResultSet indexes = connection.getMetaData().getIndexInfo(connection.getCatalog(), null, table, false, false)) {
            while (indexes.next()) if (index.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) return true;
            return false;
        }
    }

    private boolean hasCompositeSourceKey(Connection connection) throws SQLException {
        int columns = 0;
        try (ResultSet keys = connection.getMetaData().getPrimaryKeys(connection.getCatalog(), null, "knowledge_sources")) {
            while (keys.next()) columns++;
        }
        return columns == 2;
    }
}
