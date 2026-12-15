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
 * 결제는 그 발주를 올린 사람, 충전은 원래 건 칸(source_type = CHARGE_REQUEST, source_id = 신청 번호)을 보고
 * 처음 요청한 직원·점주를 찾는다. 원래 건 칸은 {@link DepositHistorySourceRunner}가 먼저 채우므로 그 뒤에 돈다.
 * 비어 있는 거래만 고치므로 여러 번 실행해도 결과가 같다. 본사가 한 환불·지급은 요청자가 없는 것이 맞아 건드리지 않는다.
 *
 * 설명 글에서 신청 번호를 찾지 않는다. 예전에는 {@code description LIKE CONCAT('…', CAST(c.id AS string), ')%')}로 찾았는데,
 * MySQL에서 표의 글자 정렬 방식(utf8mb4_unicode_ci)과 연결의 정렬 방식(utf8mb4_0900_ai_ci)이 다르면
 * "Illegal mix of collations"로 쿼리 전체가 실패해 아무 거래도 채우지 못했다 (운영 Docker MySQL).
 */
@Slf4j
@Component
@Order(60)
@RequiredArgsConstructor
public class DepositRequesterBackfillRunner implements ApplicationRunner {

    private static final String PAYMENTS =
            "UPDATE DepositHistory h SET h.requestedBy = (SELECT o.requestUser.id FROM OrderRequest o WHERE o.id = h.relatedOrderId) "
            + "WHERE h.requestedBy IS NULL AND h.type = com.jstudy.inout.payment.entity.TransactionType.PAYMENT "
            + "AND h.relatedOrderId IS NOT NULL";

    private static final String CHARGES =
            "UPDATE DepositHistory h SET h.requestedBy = (SELECT COALESCE(r.requester.id, c.requestUser.id) "
            + "FROM ChargeRequest c LEFT JOIN ChangeRequest r ON r.id = c.changeRequestId WHERE c.id = h.sourceId) "
            + "WHERE h.requestedBy IS NULL AND h.type = com.jstudy.inout.payment.entity.TransactionType.CHARGE "
            + "AND h.sourceType = com.jstudy.inout.payment.entity.DepositSourceType.CHARGE_REQUEST";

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
