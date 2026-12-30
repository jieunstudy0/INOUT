package com.jstudy.inout.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.mail.config.MailComponent;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;

/** 앱이 쓰는 Flyway 설정 그대로 빈 DB와 예전 DB(배포 서버처럼 기록 없이 테이블이 있음)를 맞춰 본다. */
@SpringBootTest
@ActiveProfiles("test")
class FlywayMigrationTest {

    @MockBean private MailComponent mailComponent;
    @Autowired private Flyway appFlyway;
    @Autowired private JdbcTemplate jdbc;
    @Value("${spring.datasource.url}") private String url;
    @Value("${spring.datasource.username}") private String username;
    @Value("${spring.datasource.password}") private String password;

    private final String name = "flyway_" + UUID.randomUUID().toString().substring(0, 8);
    private JdbcTemplate db;
    private Flyway flyway;

    @BeforeEach
    void setUp() {
        jdbc.execute("CREATE DATABASE " + name);
        var dataSource = new DriverManagerDataSource(url.replaceFirst("(//[^/]+/)[^?]+", "$1" + name), username, password);
        db = new JdbcTemplate(dataSource);
        flyway = Flyway.configure().configuration(appFlyway.getConfiguration()).dataSource(dataSource).load();
    }

    @AfterEach
    void tearDown() {
        jdbc.execute("DROP DATABASE " + name);
    }

    @Test
    @DisplayName("빈 DB에는 처음 테이블을 모두 만들고, 다시 켜면 아무것도 실행하지 않는다")
    void emptyDatabase_createsTables() {
        assertThat(flyway.migrate().migrationsExecuted).isPositive();

        assertThat(tables()).contains("user", "order_request", "push_subscription").hasSizeGreaterThan(40);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test
    @DisplayName("이미 테이블과 데이터가 있는 DB에서는 V1을 실행하지 않고 데이터를 그대로 둔다")
    void existingDatabase_keepsData() {
        db.execute("CREATE TABLE store (store_id BIGINT PRIMARY KEY, name VARCHAR(20))");
        db.update("INSERT INTO store VALUES (1, '합정점')");

        // 뒤에 추가되는 파일은 이 간단한 테이블에 맞지 않을 수 있어 V1까지만 본다
        Flyway.configure().configuration(flyway.getConfiguration()).target("1").load().migrate();

        assertThat(db.queryForObject("SELECT name FROM store", String.class)).isEqualTo("합정점");
        assertThat(tables()).containsExactlyInAnyOrder("store", "flyway_schema_history");
        assertThat(db.queryForObject("SELECT type FROM flyway_schema_history WHERE version = '1'", String.class)).isEqualTo("BASELINE");
    }

    @Test
    @DisplayName("배포를 되돌려 이전 앱이 더 새로운 DB 기록을 만나도 켜진다")
    void olderApp_ignoresNewerHistory() {
        flyway.migrate();
        db.update("INSERT INTO flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success)"
                + " VALUES (999, '999', 'newer', 'SQL', 'V999__newer.sql', 1, 'test', 1, 1)");

        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    private java.util.List<String> tables() {
        return db.queryForList("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()", String.class);
    }
}
