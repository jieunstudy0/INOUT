package com.jstudy.inout.testsupport;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 테스트가 쓰는 진짜 MySQL. 배포 서버와 같은 버전·문자 정렬 방식을 쓴다 (docker-compose.yml).
 * MySQL은 테스트 실행 전체에서 한 번만 켜고, 스프링 설정(컨텍스트)마다 DB를 따로 만든다.
 * 같은 DB를 쓰면 오래된 컨텍스트가 닫힐 때 다른 테스트의 테이블까지 지운다.
 * DB 주소를 처음 물을 때 켜므로, DB를 쓰지 않는 테스트만 돌리면 Docker가 없어도 된다.
 */
public class MySqlTestDatabase implements EnvironmentPostProcessor {

    private static final String URL_PROPERTY = "test.mysql.url";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addLast(new PropertySource<>("mysqlTestDatabase", new Object()) {
            private String url;

            @Override
            public synchronized Object getProperty(String name) {
                if (!URL_PROPERTY.equals(name)) {
                    return null;
                }
                if (url == null) {
                    url = Holder.createDatabase();
                }
                return url;
            }
        });
    }

    private static final class Holder {

        private static final MySQLContainer<?> MYSQL = start();

        private static MySQLContainer<?> start() {
            MySQLContainer<?> mysql = new MySQLContainer<>(DockerImageName.parse("mysql:8.0"))
                    .withUsername("root")
                    .withPassword("test")
                    // 끝나면 버리는 DB라 디스크 대신 메모리에 둔다
                    .withTmpFs(Map.of("/var/lib/mysql", "rw"))
                    .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_unicode_ci",
                            "--default-authentication-plugin=mysql_native_password",
                            "--max-connections=1000", "--skip-log-bin");
            mysql.withEnv("TZ", "Asia/Seoul");
            mysql.start();
            return mysql;
        }

        private static String createDatabase() {
            String name = "inout_test_" + SEQUENCE.incrementAndGet();
            try (Connection connection = DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE DATABASE " + name);
            } catch (SQLException e) {
                throw new IllegalStateException("테스트용 DB를 만들지 못했습니다: " + name, e);
            }
            // 주소 뒤의 옵션은 개발 앱(application-dev.properties)과 같다
            return "jdbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(MySQLContainer.MYSQL_PORT) + "/" + name
                    + "?useUnicode=true&characterEncoding=utf8&characterSetResults=utf8&serverTimezone=UTC&rewriteBatchedStatements=true";
        }
    }
}
