package com.my.project.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.NumberRecordKind;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper;
import com.my.project.infrastructure.persistence.mapper.NumberRecordMapper;
import com.my.project.infrastructure.persistence.repository.impl.NumberRecordRepositoryImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.yaml.snakeyaml.Yaml;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises the final schema without any legacy tables or one-off migration beans. */
class NumberRecordRepositoryIntegrationTest {
    private Connection connection;
    private String originalSchema;
    private String testSchema;
    private final LocalDate date = LocalDate.of(2026, 12, 6);

    @BeforeEach
    void setup() throws Exception {
        assumeTrue(Boolean.getBoolean("number.record.integration"));
        Map<?, ?> configuration;
        try (var input = Files.newInputStream(Path.of("../lottery-api/src/main/resources/application.yml"))) {
            configuration = new Yaml().load(input);
        }
        var source = (Map<?, ?>) ((Map<?, ?>) configuration.get("spring")).get("datasource");
        connection = DriverManager.getConnection(source.get("url").toString(), source.get("username").toString(),
            source.get("password").toString());
        originalSchema = connection.getCatalog();
        testSchema = "lottery_number_store_test_" + UUID.randomUUID().toString().replace("-", "");
        execute("CREATE DATABASE " + testSchema + " CHARACTER SET utf8mb4");
        connection.setCatalog(testSchema);
        execute("CREATE TABLE t_llm_call_log (id BIGINT PRIMARY KEY,status VARCHAR(32),model_name VARCHAR(80),finished_at TIMESTAMP)");
        execute("INSERT INTO t_llm_call_log VALUES (100,'SUCCESS','fixture-model','2026-12-05 12:00:00')");
        bootstrapSchema();
    }

    @AfterEach
    void cleanup() throws Exception {
        if (connection != null) {
            try {
                connection.setAutoCommit(true);
                connection.setCatalog(originalSchema);
                if (testSchema != null && testSchema.matches("lottery_number_store_test_[a-f0-9]{32}")) {
                    execute("DROP DATABASE " + testSchema);
                }
            } finally {
                connection.close();
            }
        }
    }

    @Test
    void bootstrapIsIdempotentAndDoesNotCreateMigrationInfrastructure() throws Exception {
        execute("INSERT INTO t_number_record(id,record_kind,record_key) VALUES (1,'PYTHON_SELECTION','fixture:1')");
        bootstrapSchema();
        assertEquals(1, scalar("SELECT COUNT(*) FROM t_number_record"));
        assertEquals(2, scalar("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"));
    }

    @Test
    void repositoryBeanStartsAndPersistsComplexTicketsWithoutMigrationBeans() throws Exception {
        var factory = factory();
        try (var session = factory.openSession(true); var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(NumberRecordMapper.class, () -> session.getMapper(NumberRecordMapper.class));
            context.register(NumberRecordRepositoryImpl.class);
            context.refresh();
            var records = context.getBean(NumberRecordRepository.class);
            var ticket = NumberRecord.builder().id(3L).recordKind(NumberRecordKind.RECOMMENDATION)
                .openDate(date).redBalls("1,2,3,4,5,6,7").blueBalls("10,11").totalBets(14)
                .coreRedBalls("1,2,3").oriRedBalls("1,2,3,4,5,6").oriBlueBall("9")
                .adjustedRedBalls("1,2,3,4,5,7").adjustedBlueBalls("10")
                .llmCallLogId(100L).llmTicketIndex(6).explanation("complex fixture").build();
            records.insertIfAbsent(List.of(ticket));
            records.insertIfAbsent(List.of(ticket));
            assertEquals(1, records.count());
            var restored = records.getById(3L);
            assertEquals("10,11", restored.getBlueBalls());
            assertEquals("1,2,3", restored.getCoreRedBalls());
            assertEquals(14, restored.getTotalBets());
            assertEquals("complex fixture", restored.getExplanation());
        }
    }

    @Test
    void replayAndQueriesKeepPythonSamplesSeparateFromRecommendationSessions() throws Exception {
        try (var session = factory().openSession(true); var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(NumberRecordMapper.class, () -> session.getMapper(NumberRecordMapper.class));
            context.register(NumberRecordRepositoryImpl.class);
            context.refresh();
            var records = context.getBean(NumberRecordRepository.class);
            var hit = NumberRecord.builder().id(1L).recordKind(NumberRecordKind.PYTHON_HIT).openDate(date)
                .redBalls("1,2,3,4,5,6").blueBalls("10").level(1).totalScore(new BigDecimal("0.8")).build();
            var selected = NumberRecord.builder().id(2L).recordKind(NumberRecordKind.PYTHON_SELECTION).openDate(date)
                .redBalls("1,2,3,4,5,6").blueBalls("10").llmCallLogId(100L).llmTicketIndex(1).build();
            var ticket = NumberRecord.builder().id(3L).recordKind(NumberRecordKind.RECOMMENDATION).openDate(date)
                .redBalls("1,2,3,4,5,6").blueBalls("10").llmCallLogId(100L).llmTicketIndex(1).build();
            records.insertIfAbsent(List.of(hit, selected, ticket));
            var repeatedHit = NumberRecord.builder().id(4L).recordKind(NumberRecordKind.PYTHON_HIT).openDate(date)
                .redBalls("1,2,3,4,5,6").blueBalls("10").level(1).build();
            records.insertIfAbsent(List.of(repeatedHit, ticket));
            assertEquals(3, records.count());
            var calls = session.getMapper(LlmCallLogMapper.class).findReviewCalls(date, date);
            assertEquals(1, calls.size());
            assertEquals(100L, calls.getFirst().id());
            assertEquals(1, records.list(Wrappers.lambdaQuery(NumberRecord.class)
                .eq(NumberRecord::getRecordKind, NumberRecordKind.PYTHON_HIT)).size());
        }
    }

    private org.apache.ibatis.session.SqlSessionFactory factory() throws Exception {
        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(NumberRecordMapper.class);
        configuration.addMapper(LlmCallLogMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setConfiguration(configuration);
        factory.setDataSource(new SingleConnectionDataSource(connection, true));
        return factory.getObject();
    }

    private void bootstrapSchema() throws Exception {
        new ResourceDatabasePopulator(new ClassPathResource("db/number-record.sql")).populate(connection);
    }

    private void execute(String sql) throws Exception {
        try (var statement = connection.createStatement()) { statement.execute(sql); }
    }

    private long scalar(String sql) throws Exception {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            assertTrue(rows.next());
            return rows.getLong(1);
        }
    }
}
