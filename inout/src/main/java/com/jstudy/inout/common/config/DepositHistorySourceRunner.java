package com.jstudy.inout.common.config;

import com.jstudy.inout.payment.entity.DepositSourceType;
import com.jstudy.inout.payment.service.LegacyDepositSourceBackfill;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.Map;

/**
 * 원래 건 칸이 비어 있는 예치금 거래(칸이 생기기 전 기록)를 시작할 때 채운다.
 * 비어 있는 거래만 고치고, 찾지 못한 거래도 UNKNOWN으로 적어 두므로 두 번째 실행부터는 할 일이 없다.
 * 500건씩 나눠 트랜잭션을 짧게 한다. 운영 DB에는 칸을 먼저 만들어야 한다 (DEPLOY.md).
 */
@Slf4j
@Component
@Order(59)
@RequiredArgsConstructor
public class DepositHistorySourceRunner implements ApplicationRunner {

    private static final int BATCH = 500;
    /** 끝나지 않는 일이 없게 막는 상한 (500 × 2,000 = 100만 건) */
    private static final int MAX_BATCHES = 2_000;

    private final LegacyDepositSourceBackfill backfill;

    @Override
    public void run(ApplicationArguments args) {
        try {
            Map<DepositSourceType, Integer> total = new EnumMap<>(DepositSourceType.class);
            for (int i = 0; i < MAX_BATCHES; i++) {
                Map<DepositSourceType, Integer> filled = backfill.fillBatch(BATCH);
                if (filled.isEmpty()) break;
                filled.forEach((type, n) -> total.merge(type, n, Integer::sum));
            }
            if (!total.isEmpty()) {
                log.info("[예치금] 예전 거래에 원래 건을 채웠습니다: {} (UNKNOWN은 설명 글로도 찾지 못한 건)", total);
            }
        } catch (Exception e) {
            // 시작 경계: 칸이 아직 없거나(운영 DB에 ALTER 전) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다
            log.warn("[예치금] 원래 건 채우기 스킵: {}", e.getMessage());
        }
    }
}
