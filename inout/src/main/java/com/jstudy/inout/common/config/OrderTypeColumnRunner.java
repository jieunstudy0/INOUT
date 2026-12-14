package com.jstudy.inout.common.config;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * order_request.order_type이 비어 있는 예전 발주를 채운다.
 *
 * 예전에는 발주 종류 칼럼이 없어 "모든 품목이 AI 제안이면 본사 구매 발주"로 추측했다.
 * 칼럼을 추가한 뒤 이미 있던 행은 비어 있으므로, 같은 기준으로 한 번 채운다.
 * 비어 있는 행만 고치므로 여러 번 실행해도 결과가 같다.
 * 네이티브 SQL 대신 JPQL을 쓴다 — 테이블 이름 따옴표 규칙이 MySQL과 테스트용 H2에서 달라서, Hibernate가 맞춰 주게 한다.
 */
@Slf4j
@Component
@Order(42)
@RequiredArgsConstructor
public class OrderTypeColumnRunner implements ApplicationRunner {

    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int[] counts = new TransactionTemplate(transactionManager).execute(status -> new int[] {
                    entityManager.createQuery(
                            "UPDATE OrderRequest o SET o.orderType = com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE "
                            + "WHERE o.orderType IS NULL "
                            + "AND EXISTS (SELECT d.orderDetailId FROM OrderDetail d WHERE d.orderRequest = o) "
                            + "AND NOT EXISTS (SELECT d.orderDetailId FROM OrderDetail d WHERE d.orderRequest = o AND d.isAiSuggested = false)")
                            .executeUpdate(),
                    entityManager.createQuery(
                            "UPDATE OrderRequest o SET o.orderType = com.jstudy.inout.order.entity.OrderType.STORE_ORDER "
                            + "WHERE o.orderType IS NULL")
                            .executeUpdate()
            });
            if (counts != null && counts[0] + counts[1] > 0) {
                log.info("[발주 종류] 비어 있던 발주를 채웠습니다: 본사 구매 {}건, 매장 발주 {}건", counts[0], counts[1]);
            }
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(슬라이스 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[발주 종류] order_type 채우기 스킵: {}", e.getMessage());
        }
    }
}
