package com.jstudy.inout.request;

import com.jstudy.inout.payment.entity.DepositSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.leave.repository.AnnualLeaveRepository;
import com.jstudy.inout.leave.service.AnnualLeaveService;
import com.jstudy.inout.notification.NotificationAwait;
import com.jstudy.inout.notification.repository.NotificationRepository;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.payment.service.DepositService;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.dto.OwnerResolveDtos.*;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.request.service.OwnerResolveService;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.entity.StoreStockChangeType;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 점주가 요청 상세에서 바로 고치는 일: 실제 데이터와 요청 완료가 함께 바뀌고, 안 되면 둘 다 그대로여야 한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class OwnerResolveFlowTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private OwnerResolveService resolveService;
    @Autowired private ChangeRequestService changeRequestService;
    @Autowired private ChangeRequestRepository requestRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private DepositService depositService;
    @Autowired private DepositAccountRepository accountRepository;
    @Autowired private DepositHistoryRepository depositHistoryRepository;
    @Autowired private AnnualLeaveRepository leaveRepository;
    @Autowired private AnnualLeaveService leaveService;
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
    private User owner;
    private User employee;
    private User coworker;
    private User otherOwner;
    private Item beans;
    private Item milk;
    private final List<Long> requestIds = new ArrayList<>();
    private final List<Long> orderIds = new ArrayList<>();
    private final List<Long> leaveIds = new ArrayList<>();

    private static final LocalDate DAY = LocalDate.now().plusDays(20);

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        store = f.store("바로처리매장");
        owner = f.user(store, "or-owner");
        employee = f.user(store, "or-emp");
        coworker = f.user(store, "or-coworker");
        otherOwner = f.user(f.store("바로처리다른매장"), "or-other-owner");
        beans = f.item("원두", 100);
        milk = f.item("우유", 100);
        depositService.chargeDeposit(owner.getId(), owner.getId(), null, DepositDto.ChargeRequest.builder().amount(100_000L).description("준비").build(), DepositSource.manual());
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> {
            requestRepository.deleteAllById(requestIds);
            orderRepository.deleteAllById(orderIds);
            leaveRepository.deleteAllById(leaveIds);
            accountRepository.findByStoreId(store.getId()).ifPresent(a -> {
                depositHistoryRepository.deleteAll(depositHistoryRepository.findByDepositAccountIdOrderByCreatedAtDesc(a.getId(), Pageable.unpaged()).getContent());
                accountRepository.delete(a);
            });
            for (User u : List.of(owner, employee, coworker, otherOwner)) {
                notificationRepository.deleteAll(notificationRepository.findAllByRecipientId(u.getId()));
            }
        });
        f.cleanUp();
    }

    // ── 매장 재고 ────────────────────────────────────────────────────

    @Test
    @DisplayName("매장 재고 정정: 실제 수량으로 맞추고 요청을 완료한다. 답변을 비우면 고친 내용이 답변이 된다")
    void stock_adjustAndDone() {
        StoreStock stock = f.storeStock(store, beans, 12, 0, null);
        Long id = request(ChangeRequestCategory.STOCK_CORRECTION, ChangeRequestRefType.STORE_STOCK, stock.getId());

        assertThat(resolveService.getTask(owner.getId(), ActorRole.OWNER, id, null).stock().quantity()).isEqualTo(12);
        resolveService.resolveStock(owner.getId(), ActorRole.OWNER, id, new StockResolve(null, 9, " "));

        assertThat(f.qtyOf(stock)).isEqualTo(9);
        assertThat(historyRepository.findAllByStoreStock_Id(stock.getId())).singleElement()
                .satisfies(h -> {
                    assertThat(h.getType()).isEqualTo(StoreStockChangeType.ADJUST);
                    assertThat(h.getChangeQty()).isEqualTo(-3);
                });
        ChangeRequest r = load(id);
        assertThat(r.getStatus()).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(r.getResponseMessage()).contains("12개에서 9개로");
        assertThat(NotificationAwait.inbox(notificationRepository, employee.getId(), 1)).isNotEmpty();
    }

    @Test
    @DisplayName("이미 끝난 요청, 다른 매장 점주, 직원, 다른 종류로는 고칠 수 없고 데이터도 그대로다")
    void stock_guards() {
        StoreStock stock = f.storeStock(store, beans, 12, 0, null);
        Long id = request(ChangeRequestCategory.STOCK_CORRECTION, ChangeRequestRefType.STORE_STOCK, stock.getId());
        StockResolve req = new StockResolve(null, 9, null);

        assertCode(() -> resolveService.resolveStock(otherOwner.getId(), ActorRole.OWNER, id, req), ErrorCode.CROSS_STORE_FORBIDDEN);
        assertCode(() -> resolveService.resolveStock(employee.getId(), ActorRole.EMPLOYEE, id, req), ErrorCode.FORBIDDEN);
        assertCode(() -> resolveService.getTask(otherOwner.getId(), ActorRole.OWNER, id, null), ErrorCode.CROSS_STORE_FORBIDDEN);
        assertCode(() -> resolveService.resolveProfile(owner.getId(), ActorRole.OWNER, id, new ProfileResolve("다른", "010", null)), ErrorCode.INVALID_REQUEST_STATUS);
        changeRequestService.cancel(employee.getId(), id);
        assertCode(() -> resolveService.resolveStock(owner.getId(), ActorRole.OWNER, id, req), ErrorCode.ALREADY_PROCESSED);

        assertThat(f.qtyOf(stock)).isEqualTo(12);
    }

    @Test
    @DisplayName("대상 없이 온 요청은 점주가 고른 대상을 고치고 요청에 적어 둔다. 대상이 있는 요청은 다른 대상을 보내도 무시한다")
    void stock_chosenTarget() {
        StoreStock bean = f.storeStock(store, beans, 12, 0, null);
        StoreStock other = f.storeStock(store, milk, 5, 0, null);
        StoreStock foreign = f.storeStock(storeRepository.findById(otherOwner.getStore().getId()).orElseThrow(), milk, 7, 0, null);
        Long open = request(ChangeRequestCategory.STOCK_CORRECTION, ChangeRequestRefType.NONE, null);
        Long linked = request(ChangeRequestCategory.STOCK_CORRECTION, ChangeRequestRefType.STORE_STOCK, bean.getId());

        assertThat(resolveService.getTask(owner.getId(), ActorRole.OWNER, open, null).options()).extracting(TargetOption::id)
                .containsExactlyInAnyOrder(bean.getId(), other.getId());
        assertCode(() -> resolveService.resolveStock(owner.getId(), ActorRole.OWNER, open, new StockResolve(null, 1, null)), ErrorCode.INVALID_REQUEST_TARGET);
        assertCode(() -> resolveService.resolveStock(owner.getId(), ActorRole.OWNER, open, new StockResolve(foreign.getId(), 1, null)), ErrorCode.CROSS_STORE_FORBIDDEN);
        assertCode(() -> resolveService.getTask(owner.getId(), ActorRole.OWNER, open, foreign.getId()), ErrorCode.CROSS_STORE_FORBIDDEN);

        resolveService.resolveStock(owner.getId(), ActorRole.OWNER, open, new StockResolve(other.getId(), 4, "세어 봤어요"));
        resolveService.resolveStock(owner.getId(), ActorRole.OWNER, linked, new StockResolve(other.getId(), 11, null));

        assertThat(f.qtyOf(other)).isEqualTo(4);
        assertThat(f.qtyOf(bean)).isEqualTo(11);
        assertThat(load(open).getRefId()).isEqualTo(other.getId());
        assertThat(load(open).getRefLabel()).isEqualTo(milk.getName());
        assertThat(load(open).getResponseMessage()).isEqualTo("세어 봤어요");
    }

    // ── 발주 ──────────────────────────────────────────────────────

    @Test
    @DisplayName("결제한 발주: 줄이면 차액을 환불하고, 0개로 바꾼 품목은 빠진다")
    void order_decreaseRefunds() {
        Long order = order(OrderStatus.ORDERED, 5, 3);   // 8,000원
        Long id = orderRequest(order);

        resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, id, lines(order, 2, 0));

        assertThat(balance()).isEqualTo(106_000L);
        assertThat(details(order)).extracting(OrderDetail::getRequestQuantity).containsExactly(2);
        OrderRequest saved = orderRepository.findById(order).orElseThrow();
        assertThat(saved.getTotalPrice()).isEqualTo(2_000L);
        assertThat(saved.getStatus()).isEqualTo(OrderStatus.ORDERED);
        assertThat(load(id).getStatus()).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(load(id).getResponseMessage()).contains("6,000원 환불");
    }

    @Test
    @DisplayName("결제한 발주: 늘리면 차액을 더 결제한다. 잔액이 모자라면 발주도 요청도 그대로다")
    void order_increasePays() {
        Long order = order(OrderStatus.ORDERED, 5, 3);
        Long id = orderRequest(order);

        assertCode(() -> resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, id, lines(order, 200, 3)), ErrorCode.INSUFFICIENT_BALANCE);
        assertThat(details(order)).extracting(OrderDetail::getRequestQuantity).containsExactly(5, 3);
        assertThat(load(id).getStatus()).isEqualTo(ChangeRequestStatus.REQUESTED);

        resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, id, lines(order, 7, 3));
        assertThat(balance()).isEqualTo(98_000L);
        assertThat(depositHistoryRepository.findAll().stream().filter(h -> order.equals(h.getRelatedOrderId()))).singleElement()
                .satisfies(h -> assertThat(h.getType()).isEqualTo(TransactionType.PAYMENT));
    }

    @Test
    @DisplayName("늘린 금액은 직원의 1일 예치금 한도에도 걸린다")
    void order_increaseDailyLimit() {
        f.tx.executeWithoutResult(t -> userRepository.findById(employee.getId()).orElseThrow().updateDailyDepositLimit(1_000L));
        Long order = order(OrderStatus.ORDERED, 5, 3);
        Long id = orderRequest(order);

        assertCode(() -> resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, id, lines(order, 7, 3)), ErrorCode.DAILY_DEPOSIT_LIMIT_EXCEEDED);
        assertThat(balance()).isEqualTo(100_000L);
    }

    @Test
    @DisplayName("결제 전 기안: 수량만 바뀌고 예치금은 그대로다. 취소해도 환불이 없다")
    void order_draftMovesNoMoney() {
        Long order = order(OrderStatus.REQUESTED, 5, 3);
        resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, orderRequest(order), lines(order, 2, 3));
        assertThat(orderRepository.findById(order).orElseThrow().getTotalPrice()).isEqualTo(5_000L);
        assertThat(orderRepository.findById(order).orElseThrow().getStatus()).isEqualTo(OrderStatus.REQUESTED);

        resolveService.cancelOrder(owner.getId(), ActorRole.OWNER, orderRequest(order), new CancelResolve(null, null));
        assertThat(orderRepository.findById(order).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(balance()).isEqualTo(100_000L);
    }

    @Test
    @DisplayName("결제한 발주 취소: 전액 환불하고 발주·품목·요청을 닫는다. 다시 취소할 수 없다")
    void order_cancelRefundsAll() {
        Long order = order(OrderStatus.ORDERED, 5, 3);
        Long id = orderRequest(order);
        Long second = orderRequest(order);

        resolveService.cancelOrder(owner.getId(), ActorRole.OWNER, id, new CancelResolve(null, null));
        assertCode(() -> resolveService.cancelOrder(owner.getId(), ActorRole.OWNER, second, new CancelResolve(null, null)), ErrorCode.INVALID_ORDER_STATUS);

        assertThat(balance()).isEqualTo(108_000L);
        assertThat(orderRepository.findById(order).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(details(order)).allMatch(d -> d.getStatus() == OrderDetailStatus.REJECTED);
        assertThat(load(second).getStatus()).isEqualTo(ChangeRequestStatus.REQUESTED);
    }

    @Test
    @DisplayName("본사가 승인했거나 품목을 하나라도 정한 발주는 고칠 수 없다")
    void order_hqHandled() {
        Long approved = order(OrderStatus.APPROVED, 5, 3);
        Long partly = order(OrderStatus.ORDERED, 5, 3);
        f.tx.executeWithoutResult(t -> orderDetailRepository.findById(details(partly).get(0).getOrderDetailId()).orElseThrow().updateStatus(OrderDetailStatus.APPROVED));

        for (Long order : List.of(approved, partly)) {
            Long id = orderRequest(order);
            assertThat(resolveService.getTask(owner.getId(), ActorRole.OWNER, id, null).order().changeable()).isFalse();
            assertCode(() -> resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, id, lines(order, 1, 1)), ErrorCode.INVALID_ORDER_STATUS);
            assertCode(() -> resolveService.cancelOrder(owner.getId(), ActorRole.OWNER, id, new CancelResolve(null, null)), ErrorCode.INVALID_ORDER_STATUS);
        }
        assertThat(balance()).isEqualTo(100_000L);
        assertThat(resolveService.getTargets(employee.getId(), ChangeRequestCategory.ORDER_CHANGE)).isEmpty();
    }

    @Test
    @DisplayName("바꾼 것이 없거나, 모두 0개이거나, 품목이 빠진 요청은 받지 않는다")
    void order_badLines() {
        Long order = order(OrderStatus.ORDERED, 5, 3);
        Long id = orderRequest(order);
        Long firstLine = details(order).get(0).getOrderDetailId();

        assertCode(() -> resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, id, lines(order, 5, 3)), ErrorCode.INVALID_ITEM_LINE);
        assertCode(() -> resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, id, lines(order, 0, 0)), ErrorCode.EMPTY_ORDER_ITEMS);
        assertCode(() -> resolveService.resolveOrder(owner.getId(), ActorRole.OWNER, id,
                new OrderResolve(null, List.of(new OrderLine(firstLine, 1)), null)), ErrorCode.INVALID_ORDER_STATUS);
        assertThat(details(order)).hasSize(2);
    }

    // ── 연차 ──────────────────────────────────────────────────────

    @Test
    @DisplayName("승인한 연차의 날짜를 바꾼다. 원래 날짜와 겹쳐도 되지만 다른 연차와는 겹칠 수 없다")
    void leave_change() {
        Long leave = leave(employee, DAY, DAY.plusDays(1), true);
        leave(employee, DAY.plusDays(5), DAY.plusDays(5), true);
        Long id = request(ChangeRequestCategory.LEAVE_CHANGE, ChangeRequestRefType.LEAVE, leave);

        assertCode(() -> change(id, DAY.plusDays(4), DAY.plusDays(5), LeaveType.ANNUAL), ErrorCode.LEAVE_PERIOD_OVERLAP);
        assertCode(() -> change(id, DAY, DAY.plusDays(1), LeaveType.HALF_DAY), ErrorCode.INVALID_LEAVE_PERIOD);
        assertCode(() -> change(id, DAY, DAY.plusDays(1), LeaveType.ANNUAL), ErrorCode.INVALID_LEAVE_PERIOD);
        change(id, DAY.plusDays(1), DAY.plusDays(3), LeaveType.ANNUAL);

        AnnualLeave saved = leaveRepository.findById(leave).orElseThrow();
        assertThat(saved.getStartDate()).isEqualTo(DAY.plusDays(1));
        assertThat(saved.getStatus()).isEqualTo(LeaveStatus.APPROVED);
        assertThat(leaveService.getRemainingLeaveDays(employee.getId())).isEqualTo(11);   // 15 - 3 - 1
        leave(employee, DAY.plusDays(10), DAY.plusDays(10), true, LeaveType.HALF_DAY);
        assertThat(leaveService.getRemainingLeaveDays(employee.getId())).as("반차는 0.5일").isEqualTo(10.5);
        assertThat(load(id).getStatus()).isEqualTo(ChangeRequestStatus.DONE);
    }

    @Test
    @DisplayName("승인한 연차를 취소하면 남은 연차가 돌아오고, 같은 날짜로 다시 신청할 수 있다")
    void leave_cancel() {
        Long leave = leave(employee, DAY, DAY.plusDays(1), true);
        Long id = request(ChangeRequestCategory.LEAVE_CHANGE, ChangeRequestRefType.LEAVE, leave);
        assertThat(leaveService.getRemainingLeaveDays(employee.getId())).isEqualTo(13);

        resolveService.cancelLeave(owner.getId(), ActorRole.OWNER, id, new CancelResolve(null, null));

        assertThat(leaveRepository.findById(leave).orElseThrow().getStatus()).isEqualTo(LeaveStatus.CANCELLED);
        assertThat(leaveService.getRemainingLeaveDays(employee.getId())).isEqualTo(15);
        assertThat(leaveRepository.existsOverlapping(employee.getId(), DAY, DAY, null)).isFalse();
        assertThat(resolveService.getTargets(employee.getId(), ChangeRequestCategory.LEAVE_CHANGE)).isEmpty();
    }

    @Test
    @DisplayName("동료의 연차는 요청할 수도 없고, 점주가 잘못 골라도 바뀌지 않는다")
    void leave_onlyRequester() {
        Long coworkerLeave = leave(coworker, DAY, DAY, true);
        assertCode(() -> request(ChangeRequestCategory.LEAVE_CHANGE, ChangeRequestRefType.LEAVE, coworkerLeave), ErrorCode.NOT_OWNER);

        Long id = request(ChangeRequestCategory.LEAVE_CHANGE, ChangeRequestRefType.NONE, null);
        assertCode(() -> resolveService.cancelLeave(owner.getId(), ActorRole.OWNER, id, new CancelResolve(coworkerLeave, null)), ErrorCode.INVALID_REQUEST_TARGET);
        assertThat(leaveRepository.findById(coworkerLeave).orElseThrow().getStatus()).isEqualTo(LeaveStatus.APPROVED);
    }

    // ── 내 정보 ─────────────────────────────────────────────────────

    @Test
    @DisplayName("내 정보 수정: 요청한 직원의 이름·연락처만 바뀌고 사진은 그대로다")
    void profile_change() {
        f.tx.executeWithoutResult(t -> userRepository.findById(employee.getId()).orElseThrow().changeBasicInfo("or-emp", "010-1111-2222", "/photo.png", LocalDate.of(2025, 3, 2)));
        Long id = request(ChangeRequestCategory.PROFILE_CHANGE, ChangeRequestRefType.NONE, null);

        assertCode(() -> resolveService.resolveProfile(owner.getId(), ActorRole.OWNER, id, new ProfileResolve("or-emp", "010-1111-2222", null)), ErrorCode.INVALID_REQUEST_TARGET);
        resolveService.resolveProfile(owner.getId(), ActorRole.OWNER, id, new ProfileResolve("or-emp", "010-9999-0000", null));

        User saved = userRepository.findById(employee.getId()).orElseThrow();
        assertThat(saved.getPhone()).isEqualTo("010-9999-0000");
        assertThat(saved.getProfileImageUrl()).isEqualTo("/photo.png");
        assertThat(saved.getHireDate()).as("입사일은 그대로").isEqualTo(LocalDate.of(2025, 3, 2));
        assertThat(load(id).getResponseMessage()).isEqualTo("연락처를 고쳤습니다");
    }

    // ──────────────────────────────────────────────────────────────

    private void change(Long requestId, LocalDate start, LocalDate end, LeaveType type) {
        resolveService.resolveLeave(owner.getId(), ActorRole.OWNER, requestId, new LeaveResolve(null, start, end, type, null));
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).extracting("code").isEqualTo(code);
    }

    private Long request(ChangeRequestCategory category, ChangeRequestRefType refType, Long refId) {
        Long id = changeRequestService.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(category).refType(refType).refId(refId).title("고쳐 주세요").content("내용").build(), null);
        requestIds.add(id);
        return id;
    }

    private Long orderRequest(Long orderId) {
        return request(ChangeRequestCategory.ORDER_CHANGE, ChangeRequestRefType.ORDER, orderId);
    }

    /** 단가 1,000원인 원두·우유 발주 */
    private Long order(OrderStatus status, int beanQty, int milkQty) {
        Long id = f.tx.execute(t -> {
            OrderRequest o = orderRepository.save(OrderRequest.builder().requestUser(userRepository.findById(employee.getId()).orElseThrow())
                    .status(status).totalPrice(1_000L * (beanQty + milkQty)).requestDate(LocalDateTime.now()).build());
            orderDetailRepository.save(OrderDetail.builder().orderRequest(o).item(beans).requestQuantity(beanQty).itemPriceSnapshot(1_000L).build());
            orderDetailRepository.save(OrderDetail.builder().orderRequest(o).item(milk).requestQuantity(milkQty).itemPriceSnapshot(1_000L).build());
            return o.getId();
        });
        orderIds.add(id);
        return id;
    }

    private List<OrderDetail> details(Long orderId) {
        return f.detailsOf(orderRepository.findById(orderId).orElseThrow());
    }

    private OrderResolve lines(Long orderId, int beanQty, int milkQty) {
        List<OrderDetail> details = details(orderId);
        return new OrderResolve(null, List.of(new OrderLine(details.get(0).getOrderDetailId(), beanQty),
                new OrderLine(details.get(1).getOrderDetailId(), milkQty)), null);
    }

    private Long leave(User user, LocalDate start, LocalDate end, boolean approved) {
        return leave(user, start, end, approved, LeaveType.ANNUAL);
    }

    private Long leave(User user, LocalDate start, LocalDate end, boolean approved, LeaveType type) {
        Long id = f.tx.execute(t -> {
            AnnualLeave l = AnnualLeave.builder().user(userRepository.findById(user.getId()).orElseThrow())
                    .startDate(start).endDate(end).type(type).build();
            if (approved) {
                l.approve(userRepository.findById(owner.getId()).orElseThrow());
            }
            return leaveRepository.save(l).getId();
        });
        leaveIds.add(id);
        return id;
    }

    private ChangeRequest load(Long requestId) {
        return requestRepository.findById(requestId).orElseThrow();
    }

    private long balance() {
        return accountRepository.findByStoreId(store.getId()).orElseThrow().getBalance();
    }
}
