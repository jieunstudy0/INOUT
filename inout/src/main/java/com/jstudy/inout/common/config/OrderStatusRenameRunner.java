package com.jstudy.inout.common.config;

import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 발주 상태 컬럼 확장 + 3단계 모델 마이그레이션.
 * MySQL ENUM/짧은 VARCHAR에 ORDERED·APPROVED 등이 없으면 Data truncated(1265)가 나므로
 * VARCHAR(30) ALTER를 먼저 수행한 뒤 PAID→ORDERED, COMPLETED→APPROVED를 반영한다.
 *
 * <p>본사 구매·생산 요청(HQ_PURCHASE)의 COMPLETED는 예전 값이 아니라 '입고 완료'라서 건드리지 않는다.
 * 예전에는 서버를 켤 때마다 입고 완료한 발주가 입고 대기로 돌아갔고, 취소한 남은 수량이 다시 '주문 중'으로 세어졌다.
 * 그렇게 돌아간 발주는 입고 배송이 끝난 것(COMPLETED)으로 알아보고 되살린다.
 */
@Slf4j
@Component
@Order(45)
@RequiredArgsConstructor
public class OrderStatusRenameRunner implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;
    private final TransactionTemplate transactionTemplate;

    @Override
    public void run(ApplicationArguments args) {
        widenStatusColumn();
        migrateLegacyValues();
    }

    private void widenStatusColumn() {
        try {
            jdbcTemplate.execute(
                    "ALTER TABLE `order_request` MODIFY COLUMN `status` VARCHAR(30) NOT NULL");
            log.info("[OrderStatus] order_request.status 컬럼을 VARCHAR(30)으로 확장했습니다.");
        } catch (Exception e) {
            log.warn("[OrderStatus] status 컬럼 ALTER 스킵: {}", e.getMessage());
        }
    }

    /** JPQL로 쓴다: 예전의 SQL 문자열은 그때 쓰던 테스트 DB(H2)에서 테이블을 못 찾아 조용히 건너뛰어, 테스트가 버그를 잡지 못했다 */
    private void migrateLegacyValues() {
        try {
            transactionTemplate.executeWithoutResult(tx -> {
                int toOrdered = entityManager.createQuery(
                        "UPDATE OrderRequest o SET o.status = :to WHERE o.status = :from")
                        .setParameter("to", OrderStatus.ORDERED).setParameter("from", OrderStatus.PAID).executeUpdate();
                int toApproved = entityManager.createQuery(
                        "UPDATE OrderRequest o SET o.status = :to WHERE o.status = :from "
                                + "AND (o.orderType IS NULL OR o.orderType <> :hq)")
                        .setParameter("to", OrderStatus.APPROVED).setParameter("from", OrderStatus.COMPLETED)
                        .setParameter("hq", OrderType.HQ_PURCHASE).executeUpdate();
                int restored = entityManager.createQuery(
                        "UPDATE OrderRequest o SET o.status = :to WHERE o.status = :from AND o.orderType = :hq "
                                + "AND o.id IN (SELECT d.orderRequest.id FROM Delivery d WHERE d.status = :done)")
                        .setParameter("to", OrderStatus.COMPLETED).setParameter("from", OrderStatus.APPROVED)
                        .setParameter("hq", OrderType.HQ_PURCHASE).setParameter("done", DeliveryStatus.COMPLETED).executeUpdate();
                if (restored > 0) {
                    log.info("[OrderStatus] 입고 대기로 잘못 돌아간 본사 입고 {}건을 입고 완료로 되살렸습니다.", restored);
                }
                if (toOrdered + toApproved > 0) {
                    log.info("[OrderStatus] 마이그레이션 — PAID→ORDERED {}건, COMPLETED→APPROVED {}건", toOrdered, toApproved);
                }
            });
        } catch (Exception e) {
            log.warn("[OrderStatus] 값 마이그레이션 스킵: {}", e.getMessage());
        }
    }
}
