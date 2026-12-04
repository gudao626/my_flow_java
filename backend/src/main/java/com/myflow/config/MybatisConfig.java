package com.myflow.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;

/** 应用数据源由 Spring Boot 的 MySQL 配置创建；这里只初始化可重复执行的表结构。 */
@Configuration
@MapperScan("com.myflow.mapper")
public class MybatisConfig {
    @Bean
    public InitializingBean initializeDatabase(DataSource dataSource) {
        return () -> new ResourceDatabasePopulator(new ClassPathResource("schema-mysql.sql"))
                .execute(dataSource);
    }
}
