package com.jstudy.inout.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * change_request.category 칼럼을 VARCHAR(30)으로 넓힌다.
 *
 * 예전 DB는 이 칼럼이 MySQL ENUM으로 만들어져 있어, 새 요청 종류(예: DEPOSIT_CHARGE)를 저장하면
 * "Data truncated"로 실패한다. ddl-auto=update는 기존 칼럼 타입을 바꾸지 않아서 시작할 때 한 번 맞춘다.
 * 이미 VARCHAR이면 같은 정의로 다시 바꿀 뿐이라 여러 번 실행해도 괜찮다.
 */
@Slf4j
@Component
@Order(41)
@RequiredArgsConstructor
public class ChangeRequestColumnRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbcTemplate.execute("ALTER TABLE `change_request` MODIFY COLUMN `category` VARCHAR(30) NOT NULL");
            log.info("[ChangeRequest] category 칼럼을 VARCHAR(30)으로 맞췄습니다.");
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(H2 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[ChangeRequest] category 칼럼 ALTER 스킵: {}", e.getMessage());
        }
        // status도 예전 DB에서는 MySQL ENUM이라 새 상태(CANCELLED)를 저장하면 "Data truncated"가 난다.
        try {
            jdbcTemplate.execute("ALTER TABLE `change_request` MODIFY COLUMN `status` VARCHAR(20) NOT NULL");
            log.info("[ChangeRequest] status 칼럼을 VARCHAR(20)으로 맞췄습니다.");
        } catch (Exception e) {
            log.warn("[ChangeRequest] status 칼럼 ALTER 스킵: {}", e.getMessage());
        }
    }
}
