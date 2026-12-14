package com.jstudy.inout.delivery.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.dto.HqReceiptDto;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.testsupport.OrderJpaTestApplication;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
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
 * 본사 [수령 확인]·[이상 신고]·배송 관리와 점주·직원 배송 조회에 쓰는 조회. 실제 쿼리(H2 MySQL 모드)로 검사한다.
 */
@DataJpaTest
@ActiveProfiles("jpa-slice")
@ContextConfiguration(classes = OrderJpaTestApplication.class)
@Import(JpaAuditConfig.class)
class DeliveryViewQueryTest {

    @Autowired private DeliveryRepository deliveryRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private ChangeRequestRepository changeRequestRepository;
    @Autowired private TestEntityManager em;

    private DeliveryViewService service;
    private Store store;
    private User emp;
    private User owner;
    private User admin;
    private Item beans;
    private Item milk;

    private Long fullOrder;     // 모두 받음
    private Long shortOrder;    // 우유를 덜 받음
    private Long notReceived;   // 배송 중, 아직 안 받음
    private Long hqPurchase;    // 본사 구매 발주 (본사 창고 입고)

    @BeforeEach
    void setUp() {
        service = new DeliveryViewService(new DeliveryService(deliveryRepository, Mockito.mock(Notifier.class)),
                deliveryRepository, orderDetailRepository, changeRequestRepository);

        store = Store.builder().name("합정점").address("서울").build();
        em.persist(store);
        emp = user("emp@test.com", "직원", store);
        owner = user("owner@test.com", "점주", store);
        admin = user("admin@test.com", "본사", null);
        ItemCategory category = ItemCategory.builder().categoryName("원두").build();
        em.persist(category);
        beans = item(category, "원두");
        milk = item(category, "우유");

        LocalDateTime now = LocalDateTime.now();
        fullOrder = order(emp, OrderType.STORE_ORDER, now.minusDays(3), emp, new int[][]{{10, 10}, {5, 5}});
        shortOrder = order(emp, OrderType.STORE_ORDER, now.minusDays(1), owner, new int[][]{{10, 10}, {6, 4}});
        notReceived = order(emp, OrderType.STORE_ORDER, null, null, new int[][]{{3, -1}});
        hqPurchase = order(admin, OrderType.HQ_PURCHASE, now.minusHours(2), admin, new int[][]{{100, 100}});

        // 덜 받은 발주에 배송 이상 신고 2건 (하나는 처리 완료), 다른 발주에 상품 정보 오류 1건 (세지 않음)
        issue(shortOrder, ChangeRequestCategory.DELIVERY_ISSUE, false);
        issue(shortOrder, ChangeRequestCategory.DELIVERY_ISSUE, true);
        issue(fullOrder, ChangeRequestCategory.ITEM_INFO, false);
        em.flush();
        em.clear();
    }

    @Test
    @DisplayName("매장이 수령 확인한 배송만, 최근에 받은 순으로 (아직 안 받은 것·본사 창고 입고는 빠진다)")
    void receivedStoreDeliveriesOnly() {
        List<HqReceiptDto> list = receipts(null, false);

        assertThat(list).extracting(HqReceiptDto::getOrderId).containsExactly(shortOrder, fullOrder);
    }

    @Test
    @DisplayName("품목별 발주·수령 수량과 덜 받은 품목 수, 수령 확인한 사람")
    void linesAndShortCount() {
        HqReceiptDto r = receipts(shortOrder, false).get(0);

        assertThat(r.getStoreName()).isEqualTo("합정점");
        assertThat(r.getReceivedByName()).isEqualTo("점주");
        assertThat(r.getRequestUserName()).isEqualTo("직원");
        assertThat(r.getItemCount()).isEqualTo(2);
        assertThat(r.getShortItemCount()).isEqualTo(1);
        assertThat(r.getOrderedTotal()).isEqualTo(16);
        assertThat(r.getReceivedTotal()).isEqualTo(14);
        assertThat(r.getLines()).extracting(HqReceiptDto.Line::getItemName, HqReceiptDto.Line::getOrderedQty,
                        HqReceiptDto.Line::getReceivedQty)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("원두", 10, 10),
                        org.assertj.core.groups.Tuple.tuple("우유", 6, 4));
    }

    @Test
    @DisplayName("덜 받은 것만 보기")
    void shortOnly() {
        assertThat(receipts(null, true)).extracting(HqReceiptDto::getOrderId).containsExactly(shortOrder);
    }

    @Test
    @DisplayName("배송 이상 신고만 센다: 전체 2건, 처리 안 된 것 1건 (상품 정보 오류는 세지 않음)")
    void issueCounts() {
        assertThat(receipts(shortOrder, false).get(0))
                .extracting(HqReceiptDto::getIssueCount, HqReceiptDto::getOpenIssueCount)
                .containsExactly(2, 1);
        assertThat(receipts(fullOrder, false).get(0).getIssueCount()).isZero();
    }

    @Test
    @DisplayName("지점별: 수령·덜 받음·미처리 신고를 지점마다 세고, 확인할 것이 많은 지점이 먼저다. 지점 거르기는 그 지점 것만, 0은 지점이 없어진 직원의 발주")
    void summaryByStore_andFilter() {
        Store quiet = Store.builder().name("가좌점").address("서울").build();
        Store none = Store.builder().name("나루점").address("서울").build();
        em.persist(quiet);
        em.persist(none);
        User quietEmp = user("quiet@test.com", "조용", quiet);
        User noneEmp = user("none@test.com", "아직", none);
        User left = user("left@test.com", "퇴사", null);
        LocalDateTime now = LocalDateTime.now();
        Long quietOrder = order(quietEmp, OrderType.STORE_ORDER, now, quietEmp, new int[][]{{2, 2}});
        order(noneEmp, OrderType.STORE_ORDER, null, null, new int[][]{{2, -1}});
        Long leftOrder = order(left, OrderType.STORE_ORDER, now.minusDays(2), left, new int[][]{{4, 1}});
        issue(notReceived, ChangeRequestCategory.DELIVERY_ISSUE, false);   // 아직 수령 확인 전인 발주의 신고는 세지 않는다
        em.flush();
        em.clear();

        List<com.jstudy.inout.delivery.dto.StoreReceiptSummary> list = service.getReceiptSummaryByStore();

        assertThat(list).extracting(s -> s.storeName().split(" ")[0] + (s.storeId() == 0 ? "(없음)" : ""), s -> s.receiptCount(), s -> s.shortCount(), s -> s.openIssueCount())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("합정점", 2, 1, 1),
                        org.assertj.core.groups.Tuple.tuple("지점(없음)", 1, 1, 0),
                        org.assertj.core.groups.Tuple.tuple("가좌점", 1, 0, 0),
                        org.assertj.core.groups.Tuple.tuple("나루점", 0, 0, 0));
        assertThat(list.get(3).lastReceivedAt()).isNull();

        java.util.function.Function<Long, List<Long>> of = storeId -> service.getStoreReceipts(null, storeId, false, PageRequest.of(0, 20))
                .getContent().stream().map(HqReceiptDto::getOrderId).toList();
        assertThat(of.apply(store.getId())).containsExactly(shortOrder, fullOrder);
        assertThat(of.apply(quiet.getId())).containsExactly(quietOrder);
        assertThat(of.apply(0L)).containsExactly(leftOrder);
        // 전체: 가장 최근에 받은 가좌점보다 확인할 것이 있는 발주가 먼저
        assertThat(of.apply(null)).containsExactly(shortOrder, leftOrder, quietOrder, fullOrder);
        assertThat(service.getStoreReceipts(null, store.getId(), false, PageRequest.of(0, 1)).getTotalElements()).isEqualTo(2);

        // 다 받은 발주라도 처리 안 한 신고가 생기면 앞으로 온다
        issue(fullOrder, ChangeRequestCategory.DELIVERY_ISSUE, false);
        em.flush();
        assertThat(of.apply(null)).containsExactly(shortOrder, leftOrder, fullOrder, quietOrder);
    }

    @Test
    @DisplayName("배송 관리 목록에 수령 시각·신고 수가 붙고, 본사 창고로 들어오는 배송은 빠진다 (상태·검색·건수도 같다)")
    void deliveryListFlags() {
        List<DeliveryDto.ListItem> list = service.getDeliveryList(null, null,
                PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"))).getContent();

        DeliveryDto.ListItem shortItem = find(list, shortOrder);
        assertThat(shortItem.getReceivedAt()).isNotNull();
        assertThat(shortItem.getIssueCount()).isEqualTo(2);
        assertThat(shortItem.getOpenIssueCount()).isEqualTo(1);

        assertThat(find(list, notReceived).getReceivedAt()).isNull();
        assertThat(find(list, notReceived).getIssueCount()).isZero();
        assertThat(list).as("본사 창고로 들어오는 배송은 [입고]에서 본다").extracting(DeliveryDto.ListItem::getOrderId).doesNotContain(hqPurchase);
    }

    @Test
    @DisplayName("목록에서 무엇을 어디서 어디로 보내는지 알 수 있다 (상태·검색으로 좁혀도 같다)")
    void deliveryListShowsItemsAndRoute() {
        PageRequest page = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        for (List<DeliveryDto.ListItem> list : List.of(
                service.getDeliveryList(null, null, page).getContent(),
                service.getDeliveryList(DeliveryStatus.COMPLETED, null, page).getContent(),
                service.getDeliveryList(null, "#" + shortOrder, page).getContent())) {
            DeliveryDto.ListItem item = find(list, shortOrder);
            assertThat(item.getFirstItemName()).isEqualTo("원두");
            assertThat(item.getItemCount()).isEqualTo(2);
            assertThat(item.getToName()).isEqualTo("합정점");
        }
        assertThat(service.getDeliveryList(DeliveryStatus.COMPLETED, null, page).getContent()).extracting(DeliveryDto.ListItem::getOrderId).doesNotContain(hqPurchase);
        assertThat(service.getDeliveryList(null, "#" + hqPurchase, page).getTotalElements()).isZero();
    }

    @Test
    @DisplayName("배송 상세: 승인된 품목만 보내는 품목으로, 반려한 품목은 따로. 시작된 발주·받은 사람·신고 수가 함께 온다")
    void deliveryDetail() {
        OrderRequest order = em.find(OrderRequest.class, shortOrder);
        order.assignProcessUser(em.find(User.class, owner.getId()));
        em.persist(OrderDetail.builder().orderRequest(order).item(em.find(Item.class, milk.getItemId())).requestQuantity(7)
                .itemPriceSnapshot(9000L).status(OrderDetailStatus.REJECTED).build());
        em.flush();
        em.clear();

        var d = service.getDeliveryDetail(shortOrder);

        assertThat(d.getOrderId()).isEqualTo(shortOrder);
        assertThat(d.getRequestUserName()).isEqualTo("직원");
        assertThat(d.getToName()).isEqualTo("합정점");
        assertThat(d.getLines()).extracting(HqReceiptDto.Line::getItemName, HqReceiptDto.Line::getOrderedQty, HqReceiptDto.Line::getReceivedQty)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("원두", 10, 10), org.assertj.core.groups.Tuple.tuple("우유", 6, 4));
        assertThat(d.getLinesTotal()).as("반려한 품목 금액은 빼고 (10 + 6) × 1,000").isEqualTo(16_000L);
        assertThat(d.getExcluded()).extracting(e -> e.itemName() + " " + e.quantity() + " " + e.statusLabel()).containsExactly("우유 7 발주 반려");
        assertThat(d.getReceivedByName()).isEqualTo("점주");
        assertThat(d.getPaidByName()).as("매장 발주의 처리자는 결제한 점주다").isEqualTo("점주");
        assertThat(d.getIssueCount()).isEqualTo(2);
        assertThat(d.getOpenIssueCount()).isEqualTo(1);

        for (Long id : List.of(999_999L, hqPurchase)) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getDeliveryDetail(id))
                    .extracting("code").isEqualTo(com.jstudy.inout.common.exception.ErrorCode.DELIVERY_NOT_FOUND);
        }
    }

    @Test
    @DisplayName("점주·직원: 우리 매장 배송만 목록과 상세로 본다. 다른 매장의 발주 번호로는 볼 수 없다")
    void storeScope() {
        Store other = Store.builder().name("가좌점").address("서울").build();
        em.persist(other);
        Long otherOrder = order(user("other@test.com", "다른직원", other), OrderType.STORE_ORDER, null, null, new int[][]{{2, -1}});
        Long leftOrder = order(user("left@test.com", "퇴사", null), OrderType.STORE_ORDER, null, null, new int[][]{{2, -1}});
        em.flush();
        em.clear();

        List<DeliveryDto.ListItem> list = service.getStoreDeliveryList(store.getId(), null, PageRequest.of(0, 20)).getContent();
        assertThat(list).extracting(DeliveryDto.ListItem::getOrderId).containsExactlyInAnyOrder(fullOrder, shortOrder, notReceived);
        assertThat(find(list, shortOrder)).extracting(DeliveryDto.ListItem::getFirstItemName, DeliveryDto.ListItem::getItemCount).containsExactly("원두", 2);

        assertThat(service.getStoreDeliveryDetail(store.getId(), notReceived).isReceiptPending()).as("배송 중이면 수령 확인할 수 있다").isTrue();
        assertThat(service.getStoreDeliveryDetail(store.getId(), fullOrder).isReceiptPending()).as("이미 받았다").isFalse();
        assertThat(service.getStoreDeliveryDetail(other.getId(), otherOrder).getLines()).hasSize(1);

        for (Long id : List.of(otherOrder, leftOrder)) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getStoreDeliveryDetail(store.getId(), id))
                    .extracting("code").isEqualTo(com.jstudy.inout.common.exception.ErrorCode.CROSS_STORE_FORBIDDEN);
        }
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.getStoreDeliveryDetail(store.getId(), hqPurchase))
                .extracting("code").isEqualTo(com.jstudy.inout.common.exception.ErrorCode.DELIVERY_NOT_FOUND);
    }

    private static DeliveryDto.ListItem find(List<DeliveryDto.ListItem> list, Long orderId) {
        return list.stream().filter(i -> i.getOrderId().equals(orderId)).findFirst().orElseThrow();
    }

    private List<HqReceiptDto> receipts(Long orderId, boolean shortOnly) {
        return service.getStoreReceipts(orderId, null, shortOnly, PageRequest.of(0, 20)).getContent();
    }

    private User user(String email, String name, Store s) {
        User u = User.builder().email(email).password("pw").name(name).phone("010-1")
                .birthday(LocalDate.of(1990, 1, 1)).store(s).deleted(false).build();
        em.persist(u);
        return u;
    }

    private Item item(ItemCategory category, String name) {
        Item item = Item.builder().name(name).unitPrice(1000L).currentStock(100).minStockLevel(10)
                .deleted(false).category(category).build();
        em.persist(item);
        return item;
    }

    /** lines: {발주 수량, 받은 수량(-1이면 기록 없음)} — 원두, 우유 순 */
    private Long order(User requester, OrderType type, LocalDateTime receivedAt, User receiver, int[][] lines) {
        OrderRequest order = OrderRequest.builder().requestUser(requester).status(OrderStatus.APPROVED)
                .orderType(type).totalPrice(1000L).requestDate(LocalDateTime.now().minusDays(5))
                .receiverName(requester.getName()).receiverPhone("010-1").destinationAddress("서울").build();
        em.persist(order);
        Item[] items = {beans, milk};
        for (int i = 0; i < lines.length; i++) {
            OrderDetail od = OrderDetail.builder().orderRequest(order).item(items[i]).requestQuantity(lines[i][0])
                    .itemPriceSnapshot(1000L).status(OrderDetailStatus.APPROVED).build();
            if (lines[i][1] >= 0) {
                od.recordReceived(lines[i][1]);
            }
            em.persist(od);
        }
        Delivery delivery = Delivery.builder().orderRequest(order).status(DeliveryStatus.SHIPPING)
                .receiverName(requester.getName()).receiverPhone("010-1").destinationAddress("서울")
                .trackingNumber("56" + order.getId()).carrier("CJ대한통운").shippedAt(LocalDateTime.now().minusDays(4))
                .build();
        if (receivedAt != null) {
            delivery.confirmReceipt(receiver, receivedAt);
        }
        em.persist(delivery);
        return order.getId();
    }

    private void issue(Long orderId, ChangeRequestCategory category, boolean done) {
        ChangeRequest r = ChangeRequest.builder().store(store).requester(emp).category(category)
                .refType(ChangeRequestRefType.ORDER).refId(orderId)
                .title("신고").content("내용").build();
        if (done) {
            r.changeStatus(admin, ChangeRequestStatus.DONE, "처리했습니다");
        }
        em.persist(r);
    }
}
