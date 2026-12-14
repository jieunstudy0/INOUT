package com.jstudy.inout.common.config;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.StoreRepository;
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
 * 소속이 비어 있는 본사 관리자를 본사("인아웃 본사") 소속으로 채운다.
 *
 * 예전에는 본사 관리자에게 매장을 두지 않아 화면에 "본점 (소속 없음)"으로 나왔다.
 * 비어 있는 관리자만 고치므로 여러 번 실행해도 결과가 같고, 퇴사한 사람은 건드리지 않는다
 * (퇴사하면 소속을 비우는 것이 규칙이다 — ResignedStoreDetachRunner).
 */
@Slf4j
@Component
@Order(56)
@RequiredArgsConstructor
public class AdminStoreBackfillRunner implements ApplicationRunner {

    private final StoreRepository storeRepository;
    private final EntityManager entityManager;
    private final PlatformTransactionManager transactionManager;

    @Override
    public void run(ApplicationArguments args) {
        try {
            Integer count = new TransactionTemplate(transactionManager).execute(status ->
                    storeRepository.findHeadquarters().map(this::fill).orElse(0));
            if (count != null && count > 0) {
                log.info("[본사 관리자] 소속이 비어 있던 {}명을 본사 소속으로 채웠습니다.", count);
            }
        } catch (Exception e) {
            // 시작 경계: 테이블이 아직 없거나(슬라이스 테스트 등) 권한이 없어도 앱은 계속 뜬다. 원인만 남긴다.
            log.warn("[본사 관리자] 소속 채우기 스킵: {}", e.getMessage());
        }
    }

    private int fill(Store headquarters) {
        return entityManager.createQuery(
                        "UPDATE User u SET u.store = :hq WHERE u.store IS NULL AND u.deleted = false AND u.status <> :resigned "
                        + "AND EXISTS (SELECT 1 FROM UserRole ur WHERE ur.user = u AND ur.role.roleName = 'ROLE_ADMIN')")
                .setParameter("hq", headquarters)
                .setParameter("resigned", UserStatus.RESIGNED)
                .executeUpdate();
    }
}
