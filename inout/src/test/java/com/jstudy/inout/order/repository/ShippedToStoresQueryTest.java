package com.jstudy.inout.order.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.testsupport.OrderJpaTestApplication;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * 본사 발주 초안의 "최근 7일 수요"는 본사가 승인해 매장으로 내보낸 양만 센다.
 * 예전에는 본사 재고 '사용' 이력 전부를 세어, 창고 숫자를 맞추는 조정 기록까지 수요로 읽었다 (TROUBLESHOOTING 5.6).
 */
@DataJpaTest
@ActiveProfiles("jpa-slice")
@ContextConfiguration(classes = OrderJpaTestApplication.class)
@Import(JpaAuditConfig.class)
class ShippedToStoresQueryTest {

    @Autowired private OrderDetailRepository repository;
    @Autowired private TestEntityManager em;

    private User user;
    private Item beans;
    private Item milk;

    @BeforeEach
    void setUp() {
        Store store = Store.builder().name("합정점").address("서울").build();
        em.persist(store);
        user = User.builder().email("emp@test.com").password("pw").name("직원").phone("010-1")
                .birthday(LocalDate.of(1990, 1, 1)).store(store).deleted(false).build();
        em.persist(user);
        ItemCategory category = ItemCategory.builder().categoryName("원두").build();
        em.persist(category);
        beans = item(category, "원두");
        milk = item(category, "우유");

        LocalDateTime now = LocalDateTime.now();
        order(now.minusDays(2), beans, 6, OrderDetailStatus.APPROVED, false);   // 센다
        order(now.minusDays(5), beans, 7, OrderDetailStatus.APPROVED, false);   // 센다
        order(now.minusDays(10), beans, 50, OrderDetailStatus.APPROVED, false); // 7일 전보다 오래됨
        order(now.minusDays(1), beans, 30, OrderDetailStatus.REJECTED, false);  // 반려
        order(now.minusDays(1), beans, 400, OrderDetailStatus.APPROVED, true);  // 본사 구매 발주(들어오는 물건)
        order(now.minusDays(1), milk, 4, OrderDetailStatus.APPROVED, false);
        em.flush();
        em.clear();
    }

    @Test
    @DisplayName("최근 7일 안에 매장으로 승인 출고된 수량만 상품별로 더한다")
    void sumsOnlyRecentApprovedStoreShipments() {
        Map<Long, Long> shipped = new HashMap<>();
        for (Object[] row : repository.sumShippedToStoresByItem(LocalDateTime.now().minusDays(7))) {
            shipped.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
        }

        assertThat(shipped).containsOnly(
                Map.entry(beans.getItemId(), 13L),
                Map.entry(milk.getItemId(), 4L));
    }

    private Item item(ItemCategory category, String name) {
        Item item = Item.builder().name(name).unitPrice(1000L).currentStock(100).minStockLevel(10)
                .deleted(false).category(category).build();
        em.persist(item);
        return item;
    }

    private void order(LocalDateTime processedAt, Item item, int qty, OrderDetailStatus status, boolean aiDraft) {
        OrderRequest order = OrderRequest.builder().requestUser(user).status(OrderStatus.APPROVED)
                .orderType(aiDraft ? com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE : com.jstudy.inout.order.entity.OrderType.STORE_ORDER)
                .totalPrice(qty * 1000L).requestDate(processedAt.minusHours(3)).processDate(processedAt)
                .receiverName("직원").receiverPhone("010-1").destinationAddress("서울").build();
        em.persist(order);
        em.persist(OrderDetail.builder().orderRequest(order).item(item).requestQuantity(qty)
                .itemPriceSnapshot(1000L).status(status).isAiSuggested(aiDraft).build());
    }
}
