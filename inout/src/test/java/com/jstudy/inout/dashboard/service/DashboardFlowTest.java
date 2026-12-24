package com.jstudy.inout.dashboard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.BDDMockito.given;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.dashboard.dto.DashboardBoardResponse;
import com.jstudy.inout.dashboard.dto.DashboardBoardResponse.DueOrder;
import com.jstudy.inout.dashboard.dto.DashboardBoardResponse.Stage;
import com.jstudy.inout.dashboard.dto.DashboardOwnerResponse;
import com.jstudy.inout.dashboard.dto.DashboardStatisticsResponse;
import com.jstudy.inout.dashboard.dto.DashboardStatisticsResponse.ItemConsumption;
import com.jstudy.inout.dashboard.dto.DashboardStatisticsResponse.MonthlyTrend;
import com.jstudy.inout.dashboard.dto.DashboardStatisticsResponse.StoreFrequency;
import com.jstudy.inout.dashboard.dto.DashboardSummaryResponse;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.inquiry.repository.InquiryRepository;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StockUsageHistory;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

/** 대시보드 숫자가 실제 데이터와 맞는지. 테스트가 끝나면 모두 되돌린다 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DashboardFlowTest {

    @MockBean private MailComponent mailComponent;

    @MockBean private InquiryRepository inquiryRepository;   // 건수만 정해 준다. 실제 조회는 InquiryRepositoryTest에서 본다

    @Autowired private DashboardOwnerService ownerService;
    @Autowired private DashboardService adminService;
    @Autowired private DashboardAggregateService aggregateService;
    @Autowired private DashboardAdminService boardService;
    @Autowired private EntityManager em;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private StoreStockRepository storeStockRepository;
    @Autowired private StoreStockHistoryRepository historyRepository;
    @Autowired private StockCountSheetRepository sheetRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private DeliveryRepository deliveryRepository;

    private StoreStockFixture f;
    private Store store;
    private Store otherStore;
    private User employee;
    private User other;
    private Item item;

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository, deliveryRepository);
        store = f.store("대시보드매장");
        otherStore = f.store("옆매장");
        employee = f.user(store, "dash-emp");
        other = f.user(otherStore, "dash-other");
        item = f.item("원두", 1000);
    }

    @Test
    @DisplayName("점주: 결제할 기안은 우리 매장 것만 세고 더한다. 도착은 오늘 도착한 것만")
    void owner_draftsAndArrivals() {
        order(employee, OrderStatus.REQUESTED, null);
        order(f.user(store, "dash-coworker"), OrderStatus.REQUESTED, null);
        order(other, OrderStatus.REQUESTED, null);
        order(employee, OrderStatus.ORDERED, null);
        f.shippedOrder(employee, DeliveryStatus.COMPLETED, List.of(item), List.of(1));
        OrderRequest old = f.shippedOrder(employee, DeliveryStatus.COMPLETED, List.of(item), List.of(1));
        f.shippedOrder(other, DeliveryStatus.COMPLETED, List.of(item), List.of(1));
        em.flush();
        em.createQuery("UPDATE Delivery d SET d.deliveredAt = :at WHERE d.orderRequest.id = :id")
                .setParameter("at", LocalDateTime.now().minusDays(1)).setParameter("id", old.getId()).executeUpdate();

        DashboardOwnerResponse r = ownerService.getSummary(employee.getId());

        assertThat(r.getDraftCount()).isEqualTo(2);
        assertThat(r.getDraftAmount()).isEqualTo(2_000);
        assertThat(r.getPendingOrderCount()).isEqualTo(1);
        assertThat(r.getArrivedTodayCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("점주: 이번 달·지난달 발주 금액은 본사로 보낸 것만, 달의 첫 순간과 마지막 순간을 제 달에 넣는다")
    void owner_monthAmounts() {
        LocalDateTime startOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        orderAt(employee, OrderStatus.ORDERED, null, startOfMonth);
        orderAt(employee, OrderStatus.APPROVED, null, startOfMonth.minusSeconds(1));
        orderAt(employee, OrderStatus.APPROVED, null, startOfMonth.minusMonths(1));
        orderAt(employee, OrderStatus.APPROVED, null, startOfMonth.minusMonths(1).minusSeconds(1));
        orderAt(employee, OrderStatus.REQUESTED, null, startOfMonth);
        orderAt(employee, OrderStatus.CANCELLED, null, startOfMonth);
        orderAt(employee, OrderStatus.REJECTED, null, startOfMonth);
        orderAt(other, OrderStatus.ORDERED, null, startOfMonth);

        DashboardOwnerResponse r = ownerService.getSummary(employee.getId());

        assertThat(r.getMonthOrderAmount()).isEqualTo(1_000);
        assertThat(r.getLastMonthOrderAmount()).isEqualTo(2_000);
    }

    @Test
    @DisplayName("본사: 기한이 이틀 안이거나 지난 매장 발주 중 도착하지 않은 것만, 급한 것부터. 지금 단계도 함께")
    void admin_dueOrders() {
        LocalDate today = LocalDate.now();
        long before = boardService.getBoard().dueOrderCount();
        OrderRequest waiting = due(order(employee, OrderStatus.ORDERED, null), today.minusYears(50));
        OrderRequest ready = due(f.shippedOrder(employee, DeliveryStatus.READY, List.of(item), List.of(1)), today.minusYears(49));
        OrderRequest shipping = due(f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(item), List.of(1)), today.minusYears(48));
        due(order(employee, OrderStatus.ORDERED, null), today.plusDays(2));
        due(order(employee, OrderStatus.ORDERED, null), today.plusDays(3));                                          // 아직 멀다
        due(f.shippedOrder(employee, DeliveryStatus.COMPLETED, List.of(item), List.of(1)), today.minusYears(60));    // 도착했다
        due(order(employee, OrderStatus.REQUESTED, null), today.minusYears(60));
        due(order(employee, OrderStatus.CANCELLED, null), today.minusYears(60));
        due(order(employee, OrderStatus.ORDERED, OrderType.HQ_PURCHASE), today.minusYears(60));

        DashboardBoardResponse board = boardService.getBoard();

        assertThat(board.dueOrderCount() - before).isEqualTo(4);
        assertThat(board.dueOrders()).extracting(DueOrder::orderId).startsWith(waiting.getId(), ready.getId(), shipping.getId());
        assertThat(board.dueOrders()).extracting(DueOrder::stage).startsWith(Stage.APPROVAL, Stage.READY, Stage.SHIPPING);
        assertThat(board.dueOrders().get(0).storeName()).isEqualTo(store.getName());
    }

    @Test
    @DisplayName("본사: 가장 오래 기다린 발주·배송은 매장 것만 고른다 (본사가 낸 입고 요청은 더 오래됐어도 아니다)")
    void admin_oldest() {
        LocalDateTime longAgo = LocalDateTime.now().minusYears(50);
        orderAt(employee, OrderStatus.ORDERED, OrderType.HQ_PURCHASE, longAgo.minusYears(1));
        orderAt(employee, OrderStatus.APPROVED, null, longAgo.minusYears(1));
        OrderRequest oldest = orderAt(other, OrderStatus.ORDERED, null, longAgo);
        orderAt(employee, OrderStatus.ORDERED, null, longAgo.plusDays(1));
        f.shippedOrder(employee, DeliveryStatus.READY, List.of(item), List.of(1));
        OrderRequest oldestReady = f.shippedOrder(other, DeliveryStatus.READY, List.of(item), List.of(1));
        OrderRequest shipping = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(item), List.of(1));
        em.flush();
        backdateDelivery(oldestReady, longAgo);
        backdateDelivery(shipping, longAgo.minusYears(1));

        DashboardBoardResponse board = boardService.getBoard();

        assertThat(board.oldestOrder().orderId()).isEqualTo(oldest.getId());
        assertThat(board.oldestOrder().storeName()).isEqualTo(otherStore.getName());
        assertThat(board.oldestDelivery().orderId()).isEqualTo(oldestReady.getId());
    }

    @Test
    @DisplayName("본사: 가장 오래된 배송 이상 신고는 끝나지 않은 것 중에서 고른다")
    void admin_oldestIssue() {
        LocalDateTime longAgo = LocalDateTime.now().minusYears(50);
        issue(store, ChangeRequestStatus.DONE, longAgo.minusDays(1));
        issue(otherStore, ChangeRequestStatus.IN_PROGRESS, longAgo);
        issue(store, ChangeRequestStatus.REQUESTED, longAgo.plusDays(1));

        assertThat(boardService.getBoard().oldestIssue().storeName()).isEqualTo(otherStore.getName());
    }

    @Test
    @DisplayName("본사 그래프: 여섯 달을 빠짐없이 주고, 본사로 보낸 매장 발주만 더하고 센다")
    void admin_monthlyAndStores() {
        LocalDateTime startOfMonth = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        DashboardStatisticsResponse before = boardService.getStatistics();
        orderAt(employee, OrderStatus.APPROVED, null, startOfMonth.minusMonths(5));
        orderAt(employee, OrderStatus.APPROVED, null, startOfMonth.minusMonths(5).minusSeconds(1));   // 일곱째 달
        orderAt(employee, OrderStatus.APPROVED, OrderType.HQ_PURCHASE, startOfMonth.minusMonths(5));
        orderAt(employee, OrderStatus.APPROVED, null, startOfMonth.minusMonths(3).plusHours(8));   // 1일 새벽도 그 달이다
        for (int i = 0; i < 300; i++) order(employee, OrderStatus.ORDERED, null);
        for (OrderStatus status : List.of(OrderStatus.REQUESTED, OrderStatus.CANCELLED, OrderStatus.REJECTED)) order(employee, status, null);

        DashboardStatisticsResponse after = boardService.getStatistics();

        assertThat(after.monthlyTrends()).extracting(MonthlyTrend::month).containsExactlyElementsOf(
                IntStream.rangeClosed(0, 5).mapToObj(i -> YearMonth.now().minusMonths(5 - i).toString()).toList());
        assertThat(after.monthlyTrends().get(0).totalAmount() - before.monthlyTrends().get(0).totalAmount()).isEqualTo(1_000);
        assertThat(after.monthlyTrends().get(1).totalAmount()).isEqualTo(before.monthlyTrends().get(1).totalAmount());
        assertThat(after.monthlyTrends().get(2).totalAmount() - before.monthlyTrends().get(2).totalAmount()).isEqualTo(1_000);
        assertThat(after.monthlyTrends().get(5).totalAmount() - before.monthlyTrends().get(5).totalAmount()).isEqualTo(300_000);
        assertThat(after.storeFrequencies()).contains(new StoreFrequency(store.getName(), 300));
    }

    @Test
    @DisplayName("본사 그래프: 많이 나간 상품에 재고 조정으로 줄인 수량은 넣지 않는다")
    void admin_topItems() {
        Item milk = f.item("우유", 1000);
        usage(item, 1_000_000, "발주 승인 차감 (#1)");
        usage(item, 5, null);
        usage(milk, 9_000_000, "[재고조정] 파손");
        usage(milk, 1_000_000, "발주 승인 차감 (#2)");

        assertThat(boardService.getStatistics().topConsumedItems()).extracting(ItemConsumption::itemName, ItemConsumption::totalConsumed)
                .startsWith(tuple(item.getName(), 1_000_005L), tuple(milk.getName(), 1_000_000L));
    }

    @Test
    @DisplayName("본사: 할 일은 저장해 둔 숫자가 있어도 바로 바뀐다. 부분 처리는 정하지 않은 품목이 남은 매장 발주만, 문의는 본사로 온 것만")
    void admin_todoIsLive() {
        aggregateService.evictCachedAggregateSummary();
        DashboardSummaryResponse before = adminService.getDashboardSummary(other);

        given(inquiryRepository.countWaitingForHq()).willReturn(2L);
        given(inquiryRepository.countWaitingForHqWithAiDraft()).willReturn(1L);
        partial(OrderType.STORE_ORDER, OrderDetailStatus.APPROVED, OrderDetailStatus.WAITING);
        partial(OrderType.STORE_ORDER, OrderDetailStatus.DELAYED, OrderDetailStatus.DELAYED);
        partial(OrderType.STORE_ORDER, OrderDetailStatus.APPROVED, OrderDetailStatus.REJECTED);
        partial(OrderType.HQ_PURCHASE, OrderDetailStatus.APPROVED, OrderDetailStatus.WAITING);

        DashboardSummaryResponse after = adminService.getDashboardSummary(other);

        assertThat(after.getWaitingInquiryCount()).isEqualTo(2);
        assertThat(after.getAiDraftInquiryCount()).isEqualTo(1);
        assertThat(after.getUndecidedOrderCount() - before.getUndecidedOrderCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("본사: 오늘 발주 건수와 오늘 주문액은 같은 발주를 센다 (취소·반려만 있으면 0건에 0원)")
    void admin_todayCountMatchesAmount() {
        aggregateService.evictCachedAggregateSummary();
        DashboardSummaryResponse before = aggregateService.getCachedAggregateSummary();
        order(employee, OrderStatus.CANCELLED, null);
        order(employee, OrderStatus.REJECTED, null);
        order(employee, OrderStatus.REQUESTED, null);
        order(employee, OrderStatus.ORDERED, OrderType.HQ_PURCHASE);
        aggregateService.evictCachedAggregateSummary();
        DashboardSummaryResponse closedOnly = aggregateService.getCachedAggregateSummary();
        order(employee, OrderStatus.ORDERED, null);
        aggregateService.evictCachedAggregateSummary();
        DashboardSummaryResponse withOne = aggregateService.getCachedAggregateSummary();
        aggregateService.evictCachedAggregateSummary();

        assertThat(closedOnly.getTodayNewOrderCount()).isEqualTo(before.getTodayNewOrderCount());
        assertThat(closedOnly.getTodayOrderAmount()).isEqualTo(before.getTodayOrderAmount());
        assertThat(withOne.getTodayNewOrderCount()).isEqualTo(before.getTodayNewOrderCount() + 1);
        assertThat(withOne.getTodayOrderAmount()).isEqualTo(before.getTodayOrderAmount() + 1_000);
    }

    private OrderRequest order(User by, OrderStatus status, OrderType type) {
        return orderAt(by, status, type, LocalDateTime.now());
    }

    private OrderRequest orderAt(User by, OrderStatus status, OrderType type, LocalDateTime at) {
        return orderRepository.save(OrderRequest.builder().requestUser(by).status(status).orderType(type).totalPrice(1_000L)
                .requestDate(at).receiverName("수령인").receiverPhone("010-0000-0000").destinationAddress("서울").build());
    }

    private void partial(OrderType type, OrderDetailStatus... details) {
        OrderRequest o = order(employee, OrderStatus.PARTIAL, type);
        for (OrderDetailStatus status : details) {
            orderDetailRepository.save(OrderDetail.builder().orderRequest(o).item(item).requestQuantity(1)
                    .itemPriceSnapshot(1_000L).status(status).build());
        }
    }

    private OrderRequest due(OrderRequest order, LocalDate dueDate) {
        em.flush();
        em.createQuery("UPDATE OrderRequest o SET o.deliveryDueDate = :due WHERE o.id = :id")
                .setParameter("due", dueDate).setParameter("id", order.getId()).executeUpdate();
        em.clear();   // 고치기 전 값이 남아 있으면 조회가 그것을 돌려준다
        return order;
    }

    private void backdateDelivery(OrderRequest order, LocalDateTime at) {
        em.createNativeQuery("UPDATE delivery SET created_at = :at WHERE order_id = :id")
                .setParameter("at", at).setParameter("id", order.getId()).executeUpdate();
        em.clear();
    }

    private void issue(Store from, ChangeRequestStatus status, LocalDateTime at) {
        User requester = from == store ? employee : other;
        ChangeRequest r = ChangeRequest.builder().store(from).requester(requester).category(ChangeRequestCategory.DELIVERY_ISSUE)
                .title("배송 이상").content("내용").refType(ChangeRequestRefType.ORDER).refId(1L).build();
        em.persist(r);
        em.flush();
        em.createQuery("UPDATE ChangeRequest r SET r.status = :status WHERE r.id = :id")
                .setParameter("status", status).setParameter("id", r.getId()).executeUpdate();
        em.createNativeQuery("UPDATE change_request SET created_at = :at WHERE request_id = :id")
                .setParameter("at", at).setParameter("id", r.getId()).executeUpdate();
        em.clear();
    }

    private void usage(Item used, int quantity, String memo) {
        em.persist(StockUsageHistory.builder().item(used).user(employee).usageQuantity(quantity).resultStock(0).memo(memo).build());
    }
}
