package com.jstudy.inout.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * stock_count_line.reason, stock_count_sheet.status 칼럼을 VARCHAR(20)으로 넓힌다.
 *
 * 예전 DB는 두 칼럼이 MySQL ENUM으로 만들어져 있어, 나중에 생긴 값(FULL_COUNT, SUPERSEDED)을 저장하면
 * "Data truncated"로 실패한다. 이미 VARCHAR이면 같은 정의로 다시 바꿀 뿐이다 (ChangeRequestColumnRunner와 같은 방식).
 */
@Slf4j
@Component
@Order(46)
@RequiredArgsConstructor
public class StockCountColumnRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        widen("stock_count_line", "reason");
        widen("stock_count_sheet", "status");
    }

    private void widen(String table, String column) {
        try {
            jdbcTemplate.execute("ALTER TABLE `" + table + "` MODIFY COLUMN `" + column + "` VARCHAR(20) NOT NULL");
            log.info("[StockCount] {}.{} 칼럼을 VARCHAR(20)으로 맞췄습니다.", table, column);
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(H2 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[StockCount] {}.{} 칼럼 ALTER 스킵: {}", table, column, e.getMessage());
        }
    }
}
