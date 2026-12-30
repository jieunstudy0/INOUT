package com.jstudy.inout.order.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.order.testsupport.OrderJpaTestApplication;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;

@DataJpaTest
@ActiveProfiles("jpa-slice")
@ContextConfiguration(classes = OrderJpaTestApplication.class)
@Import(JpaAuditConfig.class)
class OrderRequestRepositoryTest {

    @Autowired private OrderRequestRepository orderRequestRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private TestEntityManager em;

    private User testUser;
    private OrderRequest testOrder;

    @BeforeEach
    void setUp() {
        Store store = Store.builder().name("본점").address("서울").build();
        em.persist(store);

        testUser = User.builder()
                .email("order@user.com")
                .password("encoded")
                .name("발주자")
                .phone("010-1111-2222")
                .birthday(LocalDate.of(1990, 1, 1))
                .store(store)
                .deleted(false)
                .build();
        em.persist(testUser);

        ItemCategory category = ItemCategory.builder().categoryName("사무").build();
        em.persist(category);

        Item item = Item.builder()
                .name("노트")
                .unitPrice(2000L)
                .currentStock(50)
                .deleted(false)
                .category(category)
                .minStockLevel(0)
                .build();
        em.persist(item);

        testOrder = OrderRequest.builder()
                .requestUser(testUser)
                .status(OrderStatus.REQUESTED)
                .totalPrice(10000L)
                .requestDate(LocalDateTime.now())
                .receiverName(testUser.getName())
                .receiverPhone(testUser.getPhone())
                .destinationAddress(store.getAddress())
                .build();
        orderRequestRepository.save(testOrder);

        OrderDetail detail = OrderDetail.builder()
                .orderRequest(testOrder)
                .item(item)
                .requestQuantity(5)
                .itemPriceSnapshot(2000L)
                .status(OrderDetailStatus.WAITING)
                .build();
        orderDetailRepository.save(detail);

        em.flush();
        em.clear();
    }

    @Test
    @DisplayName("상태별 발주 개수를 정확히 카운트한다")
    void countByStatus() {
        long requestedCount = orderRequestRepository.countStoreOrders(OrderStatus.REQUESTED);
        long completedCount = orderRequestRepository.countStoreOrders(OrderStatus.APPROVED);

        assertThat(requestedCount).isEqualTo(1);
        assertThat(completedCount).isEqualTo(0);
    }

    @Test
    @DisplayName("@EntityGraph 적용 쿼리: 유저 ID로 조회 시 연관된 상세(Detail), 상품(Item), 매장(Store) 정보를 한 번에 조회한다")
    void findAllByRequestUser_IdOrderByRequestDateDesc() {
        List<OrderRequest> orders = orderRequestRepository
                .findAllByRequestUser_IdOrderByRequestDateDesc(testUser.getId());

        assertThat(orders).hasSize(1);

        OrderRequest foundOrder = orders.get(0);
        assertThat(foundOrder.getRequestUser().getStore().getName()).isEqualTo("본점");
        assertThat(foundOrder.getOrderDetails()).hasSize(1);
        assertThat(foundOrder.getOrderDetails().get(0).getItem().getName()).isEqualTo("노트");
    }

    @Test
    @DisplayName("@EntityGraph 커스텀 쿼리: 상태값으로 발주와 상세 정보를 함께 조회한다")
    void findAllWithDetailsByStatus() {
        List<OrderRequest> orders = orderRequestRepository.findAllWithDetailsByStatus(OrderStatus.REQUESTED);

        assertThat(orders).hasSize(1);
        assertThat(orders.get(0).getStatus()).isEqualTo(OrderStatus.REQUESTED);
        assertThat(orders.get(0).getRequestUser().getName()).isEqualTo("발주자");
    }

    @Test
    @DisplayName("발주 관리 쪽 나눔: 매장 발주만 10개씩, 같은 시각이면 번호가 큰 것부터라 쪽끼리 겹치거나 빠지지 않는다")
    void findStoreOrderIds_pages() {
        LocalDateTime same = LocalDateTime.of(2026, 12, 1, 9, 0);
        List<Long> saved = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) {
            saved.add(order(i == 0 ? OrderStatus.REJECTED : OrderStatus.ORDERED, null, same));
        }
        order(OrderStatus.ORDERED, com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE, same);   // 본사 입고 요청은 빠진다
        java.util.Collections.reverse(saved);
        List<OrderStatus> both = List.of(OrderStatus.ORDERED, OrderStatus.REJECTED);

        var first = orderRequestRepository.findStoreOrderIds(both, null, null, org.springframework.data.domain.PageRequest.of(0, 10));
        var second = orderRequestRepository.findStoreOrderIds(both, null, null, org.springframework.data.domain.PageRequest.of(1, 10));

        assertThat(first.getTotalElements()).isEqualTo(12);
        assertThat(first.getContent()).containsExactlyElementsOf(saved.subList(0, 10));
        assertThat(second.getContent()).containsExactlyElementsOf(saved.subList(10, 12));
        assertThat(orderRequestRepository.findStoreOrderIds(List.of(OrderStatus.REJECTED), null, null,
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent()).containsExactly(saved.get(11));
        assertThat(orderRequestRepository.findAllWithDetailsByIdIn(List.of(testOrder.getId())))
                .singleElement().satisfies(o -> assertThat(o.getOrderDetails()).hasSize(1));
    }

    @Test
    @DisplayName("본사 발주 숫자는 목록과 같은 기준: 직원 기안과 본사 입고 요청은 총 발주에 들어가지 않고, 오늘 발주는 취소한 것도 뺀다")
    void storeOrderCounts_matchList() {
        LocalDateTime now = LocalDateTime.now();   // setUp의 직원 기안 1건도 오늘 것이다
        order(OrderStatus.ORDERED, null, now);
        order(OrderStatus.CANCELLED, com.jstudy.inout.order.entity.OrderType.STORE_ORDER, now);
        order(OrderStatus.APPROVED, null, now.minusDays(3));
        order(OrderStatus.APPROVED, com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE, now);
        List<OrderStatus> visible = java.util.Arrays.stream(OrderStatus.values()).filter(s -> s != OrderStatus.REQUESTED).toList();

        long listed = orderRequestRepository.findStoreOrderIds(visible, null, null, org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements();

        assertThat(orderRequestRepository.countStoreOrders(null)).isEqualTo(3).isEqualTo(listed);
        assertThat(orderRequestRepository.countStoreOrders(OrderStatus.APPROVED)).isEqualTo(1);
        assertThat(orderRequestRepository.countTodayOrders(now.minusHours(1), OrderStatus.SENT_TO_HQ)).isEqualTo(1);
    }

    @Test
    @DisplayName("직원 발주 내역: 매장 번호로 찾으면 같은 매장 사람이 올린 것 전부, 사람 번호로 찾으면 그 사람 것만. 다른 매장과 본사 입고 요청은 빠지고 최근 순이다")
    void findStaffOrderIds() {
        Store store = em.find(User.class, testUser.getId()).getStore();
        User coworker = em.persist(User.builder().email("co@user.com").password("x").name("동료").phone("010-3333-4444")
                .birthday(LocalDate.of(1991, 1, 1)).store(store).deleted(false).build());
        User outsider = em.persist(User.builder().email("out@user.com").password("x").name("다른 매장").phone("010-5555-6666")
                .birthday(LocalDate.of(1992, 1, 1)).store(em.persist(Store.builder().name("분점").address("부산").build())).deleted(false).build());
        LocalDateTime later = LocalDateTime.now().plusHours(1);
        Long first = orderBy(coworker, later);
        Long second = orderBy(coworker, later);   // 같은 시각이면 번호가 큰 것부터
        orderBy(outsider, later);
        order(OrderStatus.APPROVED, com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE, later);
        var page = org.springframework.data.domain.PageRequest.of(0, 2);

        var ofStore = orderRequestRepository.findStaffOrderIds(store.getId(), null, page);
        assertThat(ofStore.getContent()).containsExactly(second, first);
        assertThat(ofStore.getTotalElements()).isEqualTo(3);
        assertThat(orderRequestRepository.findStaffOrderIds(null, testUser.getId(), page).getContent()).containsExactly(testOrder.getId());
    }

    @Test
    @DisplayName("점주 발주 목록: 우리 매장 것만 최근 순으로 쪽을 나누고, 상태를 고르면 그 상태만")
    void findOwnerOrderIds() {
        Store store = em.find(User.class, testUser.getId()).getStore();
        User outsider = em.persist(User.builder().email("out2@user.com").password("x").name("다른 매장").phone("010-5555-7777")
                .birthday(LocalDate.of(1992, 1, 1)).store(em.persist(Store.builder().name("분점").address("부산").build())).deleted(false).build());
        LocalDateTime later = LocalDateTime.now().plusHours(1);
        Long first = orderBy(testUser, later);
        Long second = orderBy(testUser, later);   // 같은 시각이면 번호가 큰 것부터
        orderBy(outsider, later);

        var page1 = orderRequestRepository.findOwnerOrderIds(store.getId(), null, org.springframework.data.domain.PageRequest.of(0, 2));
        assertThat(page1.getContent()).containsExactly(second, first);
        assertThat(page1.getTotalElements()).isEqualTo(3);
        assertThat(orderRequestRepository.findOwnerOrderIds(store.getId(), null, org.springframework.data.domain.PageRequest.of(1, 2)).getContent())
                .containsExactly(testOrder.getId());
        assertThat(orderRequestRepository.findOwnerOrderIds(store.getId(), OrderStatus.REQUESTED, org.springframework.data.domain.PageRequest.of(0, 2)).getContent())
                .containsExactly(testOrder.getId());
    }

    private Long orderBy(User user, LocalDateTime at) {
        return orderRequestRepository.save(OrderRequest.builder().requestUser(user).status(OrderStatus.ORDERED).totalPrice(1L)
                .requestDate(at).receiverName("받는이").receiverPhone("010").destinationAddress("서울").build()).getId();
    }

    private Long order(OrderStatus status, com.jstudy.inout.order.entity.OrderType type, LocalDateTime at) {
        return orderRequestRepository.save(OrderRequest.builder().requestUser(testUser).status(status).orderType(type)
                .totalPrice(1000L).requestDate(at).receiverName("받는이").receiverPhone("010-0000-0000").destinationAddress("서울").build()).getId();
    }

    @Test
    @DisplayName("발주 관리 검색: 주문번호·요청자·매장·품목으로 찾고, 쪽 번호에 쓰는 전체 건수도 같다. 본사 입고 요청과 고르지 않은 상태는 나오지 않는다")
    void findStoreOrderIds_search() {
        Long paid = storeOrder(OrderStatus.ORDERED, com.jstudy.inout.order.entity.OrderType.STORE_ORDER, "노트", "연필_HB");
        Long paid2 = storeOrder(OrderStatus.ORDERED, null, "지우개", "노트");
        storeOrder(OrderStatus.ORDERED, com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE, "연필_HB");

        assertFound("#" + paid, paid);
        assertFound("발주자", paid, paid2);
        assertFound("본점", paid, paid2);
        assertFound("연필_hb", paid);
        assertFound("연필%", new Long[0]);
        assertFound("노트", paid, paid2);   // 두 건이어야 건수 조회가 틀린 것도 드러난다 (한 건이면 PageImpl이 건수를 맞춰 버린다). 직원 기안(testOrder)은 고르지 않은 상태라 빠진다
        assertFound(null, paid, paid2);
    }

    private void assertFound(String keyword, Long... ids) {
        var k = com.jstudy.inout.common.util.SearchKeyword.of(keyword);
        var one = orderRequestRepository.findStoreOrderIds(List.of(OrderStatus.ORDERED), k.id(), k.pattern(),
                org.springframework.data.domain.PageRequest.of(0, 1));
        assertThat(one.getTotalElements()).isEqualTo(ids.length);
        assertThat(orderRequestRepository.findStoreOrderIds(List.of(OrderStatus.ORDERED), k.id(), k.pattern(),
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent()).containsExactlyInAnyOrder(ids);
    }

    private Long storeOrder(OrderStatus status, com.jstudy.inout.order.entity.OrderType type, String... itemNames) {
        OrderRequest o = orderRequestRepository.save(OrderRequest.builder().requestUser(em.find(User.class, testUser.getId()))
                .status(status).orderType(type).totalPrice(1L).requestDate(LocalDateTime.now())
                .receiverName("받는이").receiverPhone("010").destinationAddress("서울").build());
        for (String name : itemNames) {
            // 상품 이름은 하나뿐이라 이미 있으면 그것을 쓴다
            Item item = em.getEntityManager().createQuery("SELECT i FROM Item i WHERE i.name = :n", Item.class)
                    .setParameter("n", name).getResultStream().findFirst().orElseGet(() -> em.persist(Item.builder().name(name)
                            .unitPrice(1L).currentStock(1).deleted(false).minStockLevel(0)
                            .category(em.persist(ItemCategory.builder().categoryName("분류-" + name).build())).build()));
            orderDetailRepository.save(OrderDetail.builder().orderRequest(o).item(item).requestQuantity(1).itemPriceSnapshot(1L)
                    .status(OrderDetailStatus.WAITING).build());
        }
        em.flush();
        return o.getId();
    }
}
