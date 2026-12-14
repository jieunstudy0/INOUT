package com.jstudy.inout.delivery.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.testsupport.OrderJpaTestApplication;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * 본사 배송 관리 검색: 주문번호·수령인·운송장 번호·연락처로 찾는다.
 * 실제 쿼리(H2 MySQL 모드)로 검사한다.
 */
@DataJpaTest
@ActiveProfiles("jpa-slice")
@ContextConfiguration(classes = OrderJpaTestApplication.class)
@Import(JpaAuditConfig.class)
class DeliverySearchQueryTest {

    @Autowired private DeliveryRepository deliveryRepository;
    @Autowired private TestEntityManager em;

    private DeliveryService service;
    private Long orderOfHapjeong;

    @BeforeEach
    void setUp() {
        service = new DeliveryService(deliveryRepository, Mockito.mock(Notifier.class));
        Store store = Store.builder().name("합정점").address("서울").build();
        em.persist(store);
        User user = User.builder().email("emp@test.com").password("pw").name("직원").phone("010-1")
                .birthday(LocalDate.of(1990, 1, 1)).store(store).deleted(false).build();
        em.persist(user);

        orderOfHapjeong = delivery(user, "합정점 김하늘", "010-1111-2222", "561234567890", DeliveryStatus.SHIPPING);
        delivery(user, "연남점 박서준", "010-3333-4444", "569999000011", DeliveryStatus.COMPLETED);
        delivery(user, "성수점 100%_할인", "010-5555-6666", null, DeliveryStatus.READY);
        em.flush();
        em.clear();
    }

    @Test
    @DisplayName("주문번호로 찾는다 (# 을 붙여도 된다)")
    void byOrderId() {
        assertThat(orderIds(search(null, "#" + orderOfHapjeong))).contains(orderOfHapjeong);
        assertThat(receivers(search(null, String.valueOf(orderOfHapjeong)))).contains("합정점 김하늘");
    }

    @Test
    @DisplayName("수령인 이름 일부로 찾는다")
    void byReceiverName() {
        assertThat(receivers(search(null, "박서준"))).containsExactly("연남점 박서준");
    }

    @Test
    @DisplayName("운송장 번호 일부로 찾는다")
    void byTrackingNumber() {
        assertThat(receivers(search(null, "9999000"))).containsExactly("연남점 박서준");
    }

    @Test
    @DisplayName("연락처로 찾는다")
    void byPhone() {
        assertThat(receivers(search(null, "1111-2222"))).containsExactly("합정점 김하늘");
    }

    @Test
    @DisplayName("상태 필터와 함께 쓰면 그 상태 안에서만 찾는다")
    void withStatus() {
        assertThat(search(DeliveryStatus.COMPLETED, "합정점")).isEmpty();
        assertThat(receivers(search(DeliveryStatus.SHIPPING, "합정점"))).containsExactly("합정점 김하늘");
    }

    @Test
    @DisplayName("% · _ 는 글자 그대로 찾는다 (모든 배송이 걸리지 않는다)")
    void wildcardIsLiteral() {
        assertThat(receivers(search(null, "%"))).containsExactly("성수점 100%_할인");
        assertThat(receivers(search(null, "_"))).containsExactly("성수점 100%_할인");
    }

    @Test
    @DisplayName("없는 검색어면 빈 목록")
    void noMatch() {
        assertThat(search(null, "없는사람")).isEmpty();
    }

    private List<DeliveryDto.ListItem> search(DeliveryStatus status, String keyword) {
        return service.getDeliveryList(status, keyword,
                PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();
    }

    private static List<Long> orderIds(List<DeliveryDto.ListItem> items) {
        return items.stream().map(DeliveryDto.ListItem::getOrderId).toList();
    }

    private static List<String> receivers(List<DeliveryDto.ListItem> items) {
        return items.stream().map(DeliveryDto.ListItem::getReceiverName).toList();
    }

    private Long delivery(User user, String receiver, String phone, String tracking, DeliveryStatus status) {
        OrderRequest order = OrderRequest.builder().requestUser(user).status(OrderStatus.APPROVED)
                .totalPrice(1000L).requestDate(LocalDateTime.now())
                .receiverName(receiver).receiverPhone(phone).destinationAddress("서울").build();
        em.persist(order);
        em.persist(Delivery.builder().orderRequest(order).status(status).receiverName(receiver)
                .receiverPhone(phone).destinationAddress("서울").trackingNumber(tracking)
                .carrier(tracking == null ? null : "CJ대한통운").build());
        return order.getId();
    }
}
