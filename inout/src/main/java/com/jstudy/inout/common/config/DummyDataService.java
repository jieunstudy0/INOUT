package com.jstudy.inout.common.config;

import com.jstudy.inout.common.auth.entity.*;
import com.jstudy.inout.common.auth.repository.*;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.inquiry.repository.InquiryCommentRepository;
import com.jstudy.inout.inquiry.repository.InquiryRepository;
import com.jstudy.inout.leave.repository.AnnualLeaveRepository;
import com.jstudy.inout.leave.repository.LeaveDraftRepository;
import com.jstudy.inout.stock.repository.ItemSupplyCostRepository;
import com.jstudy.inout.order.repository.*;
import com.jstudy.inout.payment.repository.*;
import com.jstudy.inout.stock.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@Profile({"local", "demo", "dev"})
@RequiredArgsConstructor
public class DummyDataService {

    private final RoleRepository roleRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final ItemCategoryRepository categoryRepository;
    private final ItemRepository itemRepository;
    private final com.jstudy.inout.stock.repository.VendorRepository vendorRepository;
    private final StockReceivingHistoryRepository receivingHistoryRepository;
    private final StockUsageHistoryRepository usageHistoryRepository;
    private final DepositAccountRepository depositAccountRepository;
    private final DepositHistoryRepository depositHistoryRepository;
    private final ChargeRequestRepository chargeRequestRepository;
    private final AnnualLeaveRepository annualLeaveRepository;
    private final LeaveDraftRepository leaveDraftRepository;
    private final ItemSupplyCostRepository itemSupplyCostRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final DeliveryRepository deliveryRepository;
    private final CartDetailRepository cartDetailRepository;
    private final CartRepository cartRepository;
    private final InquiryCommentRepository inquiryCommentRepository;
    private final InquiryRepository inquiryRepository;
    private final com.jstudy.inout.stock.repository.StockCountSheetRepository stockCountSheetRepository;
    private final com.jstudy.inout.stock.repository.StoreStockHistoryRepository storeStockHistoryRepository;
    private final com.jstudy.inout.stock.repository.StoreStockRepository storeStockRepository;
    private final com.jstudy.inout.request.repository.ChangeRequestRepository changeRequestRepository;
    private final com.jstudy.inout.notification.repository.NotificationRepository notificationRepository;
    private final com.jstudy.inout.common.config.demo.DemoDataGenerator demoDataGenerator;
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    /** 모두 지우기만 한다. 새로 만들 때는 reset()을 쓴다 */
    @Transactional
    public void clearAllData() {
        deleteAllInFkSafeOrder();
    }

    /**
     * 데이터를 모두 지우고 데모 데이터를 새로 만든다. 지우기와 만들기를 한 트랜잭션으로 묶어,
     * 만들다 실패하면 지운 것까지 되돌린다 (따로 커밋하면 계정도 없는 빈 사이트가 남는다).
     * 부른 쪽은 이어서 settleDemoNotifications()를 부른다.
     */
    @Transactional
    public void reset() {
        log.info("[데모 데이터] 기존 데이터를 지우고 새로 만듭니다.");
        deleteAllInFkSafeOrder();
        demoDataGenerator.generate();
        log.info("더미 데이터 세팅이 완료되었습니다! (3역할: ADMIN / OWNER / EMPLOYEE)");
    }

    /**
     * FK 의존성 순서: 자식 → intermediate → 부모(user/store).
     * charge_request.processor_id / annual_leave.processor_id 등이 user를 참조하므로
     * user 삭제 전에 반드시 제거한다.
     */
    private void deleteAllInFkSafeOrder() {
        // 0) 매장 재고·실사·수정 요청·알림 (store·item·user를 참조하므로 가장 먼저)
        stockCountSheetRepository.deleteAll();   // 실사표 줄은 cascade로 함께 지운다
        stockCountSheetRepository.flush();
        storeStockHistoryRepository.deleteAllInBatch();
        storeStockRepository.deleteAllInBatch();
        changeRequestRepository.deleteAll();   // 품목·처리 기록은 cascade로 함께 지운다
        changeRequestRepository.flush();
        notificationRepository.deleteAllInBatch();

        // 카드 충전·근로계약서 (store·user를 참조한다). 데모가 만들지는 않지만 시연하면서 생긴다
        jdbcTemplate.update("UPDATE `work_contract` SET `previous_id` = NULL");   // 앞 계약을 가리키는 연결부터 끊는다
        for (String table : List.of("push_subscription", "card_charge_cancel", "card_charge", "work_contract_log", "work_contract_shift", "work_contract")) {
            jdbcTemplate.update("DELETE FROM `" + table + "`");
        }

        // 1) 최하위 자식
        inquiryCommentRepository.deleteAll();
        inquiryCommentRepository.flush();
        inquiryRepository.deleteAllInBatch();

        cartDetailRepository.deleteAllInBatch();
        cartRepository.deleteAllInBatch();

        deliveryRepository.deleteAllInBatch();
        orderDetailRepository.deleteAllInBatch();
        orderRequestRepository.deleteAllInBatch();

        annualLeaveRepository.deleteAllInBatch();
        leaveDraftRepository.deleteAllInBatch();
        chargeRequestRepository.deleteAllInBatch();
        depositHistoryRepository.deleteAllInBatch();
        depositAccountRepository.deleteAllInBatch();

        usageHistoryRepository.deleteAllInBatch();
        receivingHistoryRepository.deleteAllInBatch();

        // 2) intermediate
        itemSupplyCostRepository.deleteAllInBatch();   // 상품·공급처를 참조하므로 그 앞에
        itemRepository.deleteAllInBatch();
        vendorRepository.deleteAllInBatch();   // 상품·발주가 협력사를 참조하므로 그 뒤에
        categoryRepository.deleteAllInBatch();

        safeClearRefreshTokens();
        userRoleRepository.deleteAllInBatch();

        // 3) 최상위 부모
        userRepository.deleteAllInBatch();
        storeRepository.deleteAllInBatch();
        roleRepository.deleteAllInBatch();
    }

    private void safeClearRefreshTokens() {
        try {
            refreshTokenRepository.deleteAllInBatch();
        } catch (Exception e) {
            log.warn("RefreshToken 삭제 스킵 (Redis/쿠키 세션 관리 방식 사용 중): {}", e.getMessage());
        }
    }

    /**
     * 캐시를 비우고 알림을 정리한다. 캐시는 먼저 비운다 — 그대로 두면 본사 대시보드(5분)와 재고 알림(3분)에 지운 데이터가 나온다.
     * 알림 정리. 알림은 커밋 이후 다른 스레드에서 저장되므로, 저장이 끝나기를 잠깐 기다린 뒤
     * 생성 시각을 지난 7일 안으로 흩고 사람마다 최근 3건만 안 읽음으로 남긴다 (모두 "방금 전"으로 보이지 않게).
     * 트랜잭션 밖에서 불러야 한다 (reset 커밋 이후).
     */
    @CacheEvict(value = {CacheConfig.STOCK_ALERTS, CacheConfig.DASHBOARD_SUMMARY},
            allEntries = true, beforeInvocation = true)
    public void settleDemoNotifications() {
        long last = -1;
        for (int i = 0; i < 30; i++) {
            long count = notificationRepository.count();
            if (count > 0 && count == last) {
                break;
            }
            last = count;
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT `notification_id`, `recipient_id` FROM `notification` ORDER BY `recipient_id`, `notification_id` DESC");
        LocalDateTime now = LocalDateTime.now();
        Long recipient = null;
        int rank = 0;
        for (Map<String, Object> row : rows) {
            Long id = ((Number) row.get("notification_id")).longValue();
            Long to = ((Number) row.get("recipient_id")).longValue();
            rank = to.equals(recipient) ? rank + 1 : 0;
            recipient = to;
            // 최신 알림부터 몇 시간씩 앞으로 당긴다 (최근 3건은 오늘, 그다음은 하루 이상 전)
            LocalDateTime at = rank < 3 ? now.minusMinutes(20L + rank * 75L) : now.minusHours(20L + rank * 9L);
            if (at.isBefore(now.minusDays(7))) {
                at = now.minusDays(7).plusHours(rank % 24);
            }
            boolean read = rank >= 3;
            jdbcTemplate.update("UPDATE `notification` SET `created_at` = ?, `is_read` = ?, `read_at` = ? WHERE `notification_id` = ?",
                    java.sql.Timestamp.valueOf(at), read, read ? java.sql.Timestamp.valueOf(at.plusHours(1)) : null, id);
        }
        // 실사표 번호를 그날 날짜로 바꿨으므로, 알림 문구에 남은 예전 번호도 바꾼다
        // 예전 번호끼리 앞부분이 겹칠 수 있어(…-1902 / …-1902-2) 긴 번호부터 바꾼다
        demoDataGenerator.renamedSheetCodes().entrySet().stream()
                .sorted((x, y) -> y.getKey().length() - x.getKey().length())
                .forEach(e -> jdbcTemplate.update(
                        "UPDATE `notification` SET `title` = REPLACE(`title`, ?, ?), `message` = REPLACE(`message`, ?, ?)",
                        e.getKey(), e.getValue(), e.getKey(), e.getValue()));
        log.info("[데모 데이터] 알림 {}건의 시각·읽음 상태를 정리했습니다.", rows.size());
    }
}
