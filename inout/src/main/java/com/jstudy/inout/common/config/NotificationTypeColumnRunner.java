package com.jstudy.inout.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * notification.type 칼럼을 VARCHAR(40)으로 넓힌다.
 *
 * 예전 DB는 이 칼럼이 MySQL ENUM으로 만들어져 있어, 새 알림 종류(예: RECEIPT_SHORTAGE)를 저장하면
 * "Data truncated"로 실패한다. ddl-auto=update는 기존 칼럼 타입을 바꾸지 않아서 시작할 때 한 번 맞춘다.
 * 이미 VARCHAR이면 같은 정의로 다시 바꿀 뿐이라 여러 번 실행해도 괜찮다 (ChangeRequestColumnRunner와 같은 방식).
 */
@Slf4j
@Component
@Order(43)
@RequiredArgsConstructor
public class NotificationTypeColumnRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbcTemplate.execute("ALTER TABLE `notification` MODIFY COLUMN `type` VARCHAR(40) NOT NULL");
            log.info("[Notification] type 칼럼을 VARCHAR(40)으로 맞췄습니다.");
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(H2 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[Notification] type 칼럼 ALTER 스킵: {}", e.getMessage());
        }
    }
}
