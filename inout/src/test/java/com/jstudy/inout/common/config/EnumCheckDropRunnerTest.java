package com.jstudy.inout.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.notification.entity.Notification;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.repository.NotificationRepository;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** 배포 서버에서 있었던 일: 예전에 만든 테이블이 새 알림 종류를 거절해, 배송 도착 알림이 저장되지 않았다. */
@SpringBootTest
@ActiveProfiles("test")
class EnumCheckDropRunnerTest {

    private static final long NOBODY = 987_654_321L;

    @MockBean private MailComponent mailComponent;

    @Autowired private EnumCheckDropRunner runner;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private NotificationRepository notifications;

    @AfterEach
    void tearDown() {
        notifications.deleteAll(notifications.findAllByRecipientId(NOBODY));
        jdbc.execute("DROP TABLE IF EXISTS check_sample");
    }

    @Test
    @DisplayName("앱이 켜지면 하이버네이트가 만든 enum 값 제한이 남아 있지 않다")
    void startup_leavesNoEnumCheck() {
        assertThat(checks()).isEmpty();
    }

    @Test
    @DisplayName("옛 종류만 허용하던 알림 테이블도 새 종류(배송 도착)를 저장할 수 있게 된다")
    void oldTable_acceptsNewType() {
        jdbc.execute("ALTER TABLE notification ADD CONSTRAINT notification_chk_1 CHECK (type IN ('ORDER_APPROVED','DELIVERY_SHIPPED'))");
        assertThatThrownBy(this::saveArrived).hasMessageContaining("notification_chk_1");

        runner.run(null);

        saveArrived();
        assertThat(notifications.findAllByRecipientId(NOBODY)).hasSize(1);
    }

    @Test
    @DisplayName("직접 만든 규칙과 값 목록이 아닌 규칙은 그대로 둔다")
    void otherChecks_areKept() {
        jdbc.execute("CREATE TABLE check_sample (qty INT, kind VARCHAR(10), CONSTRAINT kind_rule CHECK (kind IN ('A','B')), CHECK (qty >= 0))");

        runner.run(null);

        assertThat(checks()).containsExactlyInAnyOrder("kind_rule", "check_sample_chk_1");
    }

    private void saveArrived() {
        notifications.saveAndFlush(Notification.of(NOBODY, NotificationType.DELIVERY_ARRIVED, "도착", null, null));
    }

    private List<String> checks() {
        return jdbc.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.CHECK_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE()", String.class);
    }
}
