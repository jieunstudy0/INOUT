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
 * annual_leave.store_id가 비어 있는 예전 연차 신청을 채운다.
 *
 * 연차를 쓴 매장 칼럼을 새로 만들었기 때문에, 이미 있던 신청은 비어 있다.
 * 그때의 매장 기록은 없으므로 직원의 지금 소속 매장으로 채운다 (가장 가까운 추정).
 * 비어 있는 행만 고치므로 여러 번 실행해도 결과가 같다. JPQL을 쓰는 이유는 OrderTypeColumnRunner와 같다.
 */
@Slf4j
@Component
@Order(44)
@RequiredArgsConstructor
public class LeaveStoreBackfillRunner implements ApplicationRunner {

    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    @Override
    public void run(ApplicationArguments args) {
        try {
            Integer count = new TransactionTemplate(transactionManager).execute(status ->
                    entityManager.createQuery(
                            "UPDATE AnnualLeave a SET a.store = (SELECT u.store FROM User u WHERE u = a.user) "
                            + "WHERE a.store IS NULL")
                            .executeUpdate());
            if (count != null && count > 0) {
                log.info("[연차 매장] 비어 있던 연차 신청 {}건에 매장을 채웠습니다.", count);
            }
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(슬라이스 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[연차 매장] store_id 채우기 스킵: {}", e.getMessage());
        }
    }
}
