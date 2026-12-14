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
 * 요청자를 저장하기 전에 생긴 예치금 거래에 요청자를 채운다.
 *
 * 결제는 그 발주를 올린 사람, 충전은 승인한 신청 번호(설명에 적혀 있다)를 보고 처음 요청한 직원·점주를 찾는다.
 * 비어 있는 거래만 고치므로 여러 번 실행해도 결과가 같다. 본사가 한 환불·지급은 요청자가 없는 것이 맞아 건드리지 않는다.
 */
@Slf4j
@Component
@Order(57)
@RequiredArgsConstructor
public class DepositRequesterBackfillRunner implements ApplicationRunner {

    private static final String PAYMENTS =
            "UPDATE DepositHistory h SET h.requestedBy = (SELECT o.requestUser.id FROM OrderRequest o WHERE o.id = h.relatedOrderId) "
            + "WHERE h.requestedBy IS NULL AND h.type = com.jstudy.inout.payment.entity.TransactionType.PAYMENT "
            + "AND h.relatedOrderId IS NOT NULL";

    /** 설명이 '예치금 충전 요청 승인 (요청번호: 5)…'(실제 승인) 또는 '예치금 충전 승인 (요청 #5)'(데모 데이터)인 신청 */
    private static final String SAME_CHARGE =
            "(h.description LIKE CONCAT('예치금 충전 요청 승인 (요청번호: ', CAST(c.id AS string), ')%') "
            + "OR h.description = CONCAT('예치금 충전 승인 (요청 #', CAST(c.id AS string), ')'))";

    private static final String CHARGES =
            "UPDATE DepositHistory h SET h.requestedBy = (SELECT COALESCE(r.requester.id, c.requestUser.id) "
            + "FROM ChargeRequest c LEFT JOIN ChangeRequest r ON r.id = c.changeRequestId WHERE " + SAME_CHARGE + ") "
            + "WHERE h.requestedBy IS NULL AND h.type = com.jstudy.inout.payment.entity.TransactionType.CHARGE "
            + "AND h.description LIKE '예치금 충전 %승인 (요청%'";

    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    @Override
    public void run(ApplicationArguments args) {
        try {
            Integer count = new TransactionTemplate(transactionManager).execute(status ->
                    entityManager.createQuery(PAYMENTS).executeUpdate() + entityManager.createQuery(CHARGES).executeUpdate());
            if (count != null && count > 0) {
                log.info("[예치금] 예전 거래 {}건에서 요청자를 찾아봤습니다.", count);
            }
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(슬라이스 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[예치금] 요청자 채우기 스킵: {}", e.getMessage());
        }
    }
}
