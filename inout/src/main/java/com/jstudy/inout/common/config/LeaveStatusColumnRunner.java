package com.jstudy.inout.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * annual_leave.status 칼럼을 VARCHAR(20)으로 넓힌다.
 * 예전 DB는 MySQL ENUM이라 새 상태(CANCELLED)를 저장하면 "Data truncated"로 실패한다 (ChangeRequestColumnRunner와 같은 이유).
 * 여러 번 실행해도 괜찮다.
 */
@Slf4j
@Component
@Order(47)
@RequiredArgsConstructor
public class LeaveStatusColumnRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbcTemplate.execute("ALTER TABLE `annual_leave` MODIFY COLUMN `status` VARCHAR(20) NOT NULL");
            log.info("[연차] status 칼럼을 VARCHAR(20)으로 맞췄습니다.");
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(H2 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[연차] status 칼럼 ALTER 스킵: {}", e.getMessage());
        }
    }
}
