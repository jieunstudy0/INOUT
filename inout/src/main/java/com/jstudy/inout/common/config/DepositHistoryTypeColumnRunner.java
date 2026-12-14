package com.jstudy.inout.common.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * deposit_history.type 칼럼을 VARCHAR(20)으로 넓힌다.
 *
 * 예전 DB는 이 칼럼이 MySQL ENUM('CHARGE','PAYMENT','REFUND')로 만들어져 있어, 새 거래 종류(CARD_CANCEL — 카드 충전 취소)를
 * 저장하면 "Data truncated"로 실패한다. ddl-auto=update는 기존 칼럼 타입을 바꾸지 않아서 시작할 때 한 번 맞춘다.
 * 이미 VARCHAR이면 같은 정의로 다시 바꿀 뿐이라 여러 번 실행해도 괜찮다 (NotificationTypeColumnRunner와 같은 방식).
 */
@Slf4j
@Component
@Order(48)
@RequiredArgsConstructor
public class DepositHistoryTypeColumnRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbcTemplate.execute("ALTER TABLE `deposit_history` MODIFY COLUMN `type` VARCHAR(20) NOT NULL");
            log.info("[Deposit] deposit_history.type 칼럼을 VARCHAR(20)으로 맞췄습니다.");
            // 예전에는 카드 취소 실패로 되돌린 돈을 충전(CHARGE)으로 남겼다. 이번 달 충전에 더해지지 않게 종류를 바로잡는다 (여러 번 실행해도 같다)
            int fixed = jdbcTemplate.update("UPDATE `deposit_history` SET `type` = 'CARD_CANCEL_REVERT' "
                    + "WHERE `type` = 'CHARGE' AND `description` LIKE '카드 충전 취소 실패로 되돌림%'");
            if (fixed > 0) {
                log.info("[Deposit] 카드 취소 되돌림 내역 {}건의 종류를 CARD_CANCEL_REVERT로 바꿨습니다.", fixed);
            }
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(H2 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[Deposit] deposit_history.type 칼럼 ALTER 스킵: {}", e.getMessage());
        }
    }
}
