package com.jstudy.inout.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.order.dto.BulkOrderRequest;
import com.jstudy.inout.order.dto.OrderApproveRequest;
import com.jstudy.inout.order.dto.BulkOrderResponse;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 트러블슈팅 #1 회귀 테스트 — "일부 품목만 재고가 차감된 채 전액 환불되던 문제".
 *
 * 예전 코드는 한 반복문에서 품목별로 검사와 차감을 함께 했기 때문에, 마지막 품목에서 재고 부족이 나면
 * 앞 품목의 차감이 영속성 컨텍스트에 남은 채 환불·반려와 함께 커밋됐다.
 * 지금 코드는 모든 품목을 먼저 검사하고, 전부 통과했을 때만 차감한다.
 * 이 테스트는 그 순서가 다시 섞이면 실패한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class OrderApprovalPartialStockTest {

    private static final long INITIAL_BALANCE = 100_000L;

    // 품목 A·B는 재고가 충분하고, 마지막 품목 C만 부족하다.
    private static final int STOCK_A = 10, QTY_A = 2;
    private static final int STOCK_B = 10, QTY_B = 3;
    private static final int STOCK_C = 1,  QTY_C = 5;
    private static final long PRICE = 1_000L;
    private static final long ORDER_TOTAL = PRICE * (QTY_A + QTY_B + QTY_C);

    @MockBean private MailComponent mailComponent;
    @MockBean private DeliveryService deliveryService;

    @Autowired private OrderApprovalTxService orderApprovalTxService;
    @Autowired private OrderAdmService orderAdmService;
    @Autowired private OrderChangeService orderChangeService;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository itemCategoryRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private OrderRequestRepository orderRequestRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private DepositAccountRepository depositAccountRepository;
    @Autowired private DepositHistoryRepository depositHistoryRepository;
    @Autowired private StockUsageHistoryRepository stockUsageHistoryRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private Store store;
    private User admin;
    private User employee;
    private ItemCategory category;
    private Item itemA, itemB, itemC;
    private DepositAccount account;
    private OrderRequest order;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);

        tx.executeWithoutResult(s -> {
            store = storeRepository.save(Store.builder()
                    .name("부분차감매장-" + suffix)
                    .address("서울시 테스트구 " + suffix)
                    .build());
            admin = userRepository.save(user("admin-" + suffix, "관리자"));
            employee = userRepository.save(user("emp-" + suffix, "직원"));
            category = itemCategoryRepository.save(ItemCategory.builder()
                    .categoryName("부분차감카테고리-" + suffix)
                    .build());

            itemA = itemRepository.save(item("A-" + suffix, STOCK_A));
            itemB = itemRepository.save(item("B-" + suffix, STOCK_B));
            itemC = itemRepository.save(item("C-" + suffix, STOCK_C));

            // 점주 결제가 이미 끝난 상태(ORDERED)를 만든다: 잔액에서 주문 금액이 빠져 있다.
            account = depositAccountRepository.save(DepositAccount.builder()
                    .store(store)
                    .balance(INITIAL_BALANCE - ORDER_TOTAL)
                    .build());

            order = orderRequestRepository.save(OrderRequest.builder()
                    .requestUser(employee)
                    .status(OrderStatus.ORDERED)
                    .totalPrice(ORDER_TOTAL)
                    .requestDate(LocalDateTime.now())
                    .receiverName("수령인")
                    .receiverPhone("010-0000-0000")
                    .destinationAddress("서울시 테스트구 1번지")
                    .build());

            // 저장 순서 = 검사 순서. 부족한 품목 C를 마지막에 둬야 예전 버그가 재현된다.
            orderDetailRepository.save(detail(itemA, QTY_A));
            orderDetailRepository.save(detail(itemB, QTY_B));
            orderDetailRepository.save(detail(itemC, QTY_C));
        });
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(s -> depositHistoryRepository.deleteAll(
                depositHistoryRepository
                        .findByDepositAccountIdOrderByCreatedAtDesc(account.getId(), Pageable.unpaged())
                        .getContent()));
        tx.executeWithoutResult(s -> {
            for (Item item : List.of(itemA, itemB, itemC)) {
                stockUsageHistoryRepository.deleteAll(
                        stockUsageHistoryRepository.findAllByItem_ItemId(item.getItemId()));
            }
        });
        tx.executeWithoutResult(s -> {
            orderDetailRepository.deleteAll(orderDetailRepository.findAll().stream()
                    .filter(d -> d.getOrderRequest().getId().equals(order.getId()))
                    .toList());
            orderRequestRepository.deleteById(order.getId());
        });
        tx.executeWithoutResult(s -> {
            depositAccountRepository.deleteById(account.getId());
            itemRepository.deleteAllById(List.of(itemA.getItemId(), itemB.getItemId(), itemC.getItemId()));
            itemCategoryRepository.deleteById(category.getCategoryId());
            userRepository.deleteAllById(List.of(admin.getId(), employee.getId()));
            storeRepository.delete(store);
        });
    }

    @Test
    @DisplayName("[트러블슈팅 #1] 마지막 품목만 재고가 부족하면 앞 품목도 차감되지 않고, 전액 환불 후 반려된다")
    void lastItemShortage_noPartialDeduction_fullRefund() {
        boolean approved = orderApprovalTxService.processSingleOrderApproval(order.getId(), admin.getId(), key());

        assertThat(approved).as("재고 부족이므로 승인되지 않아야 한다").isFalse();

        // 1) 재고: 세 품목 모두 처음 그대로여야 한다. (예전 버그에서는 A·B가 줄어 있었다)
        assertThat(stockOf(itemA)).as("품목 A 재고는 그대로").isEqualTo(STOCK_A);
        assertThat(stockOf(itemB)).as("품목 B 재고는 그대로").isEqualTo(STOCK_B);
        assertThat(stockOf(itemC)).as("품목 C 재고는 그대로").isEqualTo(STOCK_C);

        // 2) 재고 사용 이력도 한 건도 남지 않아야 한다.
        tx.executeWithoutResult(s -> {
            for (Item item : List.of(itemA, itemB, itemC)) {
                assertThat(stockUsageHistoryRepository.findAllByItem_ItemId(item.getItemId()))
                        .as("품목 %s의 사용 이력은 없어야 한다", item.getName())
                        .isEmpty();
            }
        });

        // 3) 주문과 모든 상세 품목이 반려 상태여야 한다.
        tx.executeWithoutResult(s -> {
            OrderRequest reloaded = orderRequestRepository.findByIdWithDetails(order.getId()).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(OrderStatus.REJECTED);
            assertThat(reloaded.getRejectReason()).startsWith("재고 부족 자동 취소");
            assertThat(reloaded.getOrderDetails())
                    .extracting(OrderDetail::getStatus)
                    .hasSize(3)
                    .containsOnly(OrderDetailStatus.REJECTED);
        });

        // 4) 예치금: 주문 금액 전액이 REFUND 이력 1건으로 돌아와 결제 전 잔액이 되어야 한다.
        tx.executeWithoutResult(s -> {
            List<DepositHistory> histories = new ArrayList<>(depositHistoryRepository
                    .findByDepositAccountIdOrderByCreatedAtDesc(account.getId(), Pageable.unpaged())
                    .getContent());
            assertThat(histories).hasSize(1);
            assertThat(histories.get(0).getType()).isEqualTo(TransactionType.REFUND);
            assertThat(histories.get(0).getAmount()).isEqualTo(ORDER_TOTAL);

            DepositAccount reloadedAccount = depositAccountRepository.findById(account.getId()).orElseThrow();
            assertThat(reloadedAccount.getBalance()).isEqualTo(INITIAL_BALANCE);
        });
    }

    @Test
    @DisplayName("[원가] 한꺼번에 승인하든 품목별로 승인하든 나갈 때의 평균 원가가 남고, 그 뒤 원가가 바뀌어도 그대로다")
    void approval_keepsCostAtShipment() {
        tx.executeWithoutResult(s -> {
            itemRepository.findById(itemA.getItemId()).orElseThrow().correctAverageCost(640L);
            itemRepository.findById(itemC.getItemId()).orElseThrow().receiveStock(10, 700L);
        });   // 품목 B는 원가를 적지 않았다
        Long lineA = tx.execute(s -> orderRequestRepository.findByIdWithDetails(order.getId()).orElseThrow().getOrderDetails().stream()
                .filter(d -> d.getItem().getItemId().equals(itemA.getItemId())).findFirst().orElseThrow().getOrderDetailId());

        orderAdmService.processOrderItems(order.getId(), new com.jstudy.inout.order.dto.OrderProcessRequest(List.of(
                new com.jstudy.inout.order.dto.OrderProcessRequest.ItemStatusUpdate(lineA, OrderDetailStatus.APPROVED, null)), key()), admin.getId());
        assertThat(costAtShipment(itemA)).isEqualTo(640L);

        // 품목별 처리 전으로 되돌려 한꺼번에 승인하는 길도 본다
        markOrder(OrderStatus.ORDERED, OrderDetailStatus.WAITING);
        assertThat(orderApprovalTxService.processSingleOrderApproval(order.getId(), admin.getId(), key())).isTrue();
        tx.executeWithoutResult(s -> itemRepository.findById(itemA.getItemId()).orElseThrow().correctAverageCost(9_999L));

        assertThat(costAtShipment(itemA)).isEqualTo(640L);
        assertThat(costAtShipment(itemB)).as("모르는 원가는 0원이 아니라 빈 값").isNull();
        assertThat(costAtShipment(itemC)).isEqualTo(700L);
    }

    private Long costAtShipment(Item item) {
        return tx.execute(s -> {
            OrderDetail line = orderRequestRepository.findByIdWithDetails(order.getId()).orElseThrow().getOrderDetails().stream()
                    .filter(d -> d.getItem().getItemId().equals(item.getItemId())).findFirst().orElseThrow();
            assertThat(line.getShippedAt()).isNotNull();
            return line.getUnitCost();
        });
    }

    @Test
    @DisplayName("[일괄 승인] 이미 반려·환불된 발주는 다시 승인되지 않고 배송도 만들지 않는다")
    void bulkApprove_rejectedOrder_staysRejected() {
        markOrder(OrderStatus.REJECTED, OrderDetailStatus.REJECTED);

        BulkOrderResponse result = orderAdmService.bulkApproveOrders(bulk(), admin.getId());

        assertThat(result.getSuccessCount()).isZero();
        assertThat(result.getFailureCount()).isEqualTo(1);
        assertOrderUntouched(OrderStatus.REJECTED);
    }

    @Test
    @DisplayName("[일괄 승인] 점주 결제 전(직원 기안) 발주는 승인되지 않고 재고도 빠지지 않는다")
    void bulkApprove_unpaidOrder_notApproved() {
        markOrder(OrderStatus.REQUESTED, OrderDetailStatus.WAITING);

        BulkOrderResponse result = orderAdmService.bulkApproveOrders(bulk(), admin.getId());

        assertThat(result.getSuccessCount()).isZero();
        assertThat(result.getFailureCount()).isEqualTo(1);
        assertOrderUntouched(OrderStatus.REQUESTED);
    }

    @Test
    @DisplayName("[승인·반려 동시] 반려가 먼저 끝난 뒤 들어온 승인은 거부되고, 환불은 한 번만 된다")
    void approveAfterReject_refusedAndRefundedOnce() {
        orderAdmService.rejectOrder(order.getId(), admin.getId(), reason("공급 중단"));

        assertThatThrownBy(() -> orderApprovalTxService.processSingleOrderApproval(order.getId(), admin.getId(), key()))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("INVALID_ORDER_STATUS");

        tx.executeWithoutResult(s -> {
            assertThat(orderRequestRepository.findById(order.getId()).orElseThrow().getStatus())
                    .isEqualTo(OrderStatus.REJECTED);
            assertThat(depositHistoryRepository
                    .findByDepositAccountIdOrderByCreatedAtDesc(account.getId(), Pageable.unpaged()).getContent())
                    .extracting(DepositHistory::getType).containsExactly(TransactionType.REFUND);
        });
        verify(deliveryService, never()).createDeliveryIfAbsentForCompletedOrder(any());
    }

    @Test
    @DisplayName("[품목별 처리 후] 일부 품목이 이미 처리된 발주는 한꺼번에 승인·반려하지 않는다 (전액 이중 환불 방지)")
    void partiallyProcessedOrder_bulkPathRefused() {
        // 품목 A만 먼저 반려(부분 환불)된 상태 — 마지막 품목 C는 재고가 부족해 예전 코드는 전액을 다시 환불했다
        tx.executeWithoutResult(s -> orderRequestRepository.findByIdWithDetails(order.getId()).orElseThrow()
                .getOrderDetails().get(0).updateStatus(OrderDetailStatus.REJECTED));

        assertThatThrownBy(() -> orderApprovalTxService.processSingleOrderApproval(order.getId(), admin.getId(), key()))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("INVALID_ORDER_STATUS");
        assertThatThrownBy(() -> orderApprovalTxService.processSingleOrderRejection(order.getId(), admin.getId(), "반려", key()))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("INVALID_ORDER_STATUS");

        assertOrderUntouched(OrderStatus.ORDERED);
    }

    @Test
    @DisplayName("[사유 필수] 전체 반려·품목 반려·품목 대기는 사유가 없으면 아무것도 바꾸지 않는다")
    void rejectOrHold_withoutReason_refused() {
        List<Long> ids = detailIds();
        for (String blank : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> orderAdmService.rejectOrder(order.getId(), admin.getId(), reason(blank)))
                    .extracting("resultCode").isEqualTo("REJECT_REASON_REQUIRED");
            // 첫 품목은 사유가 있고 둘째만 없어도 첫 품목까지 그대로여야 한다
            assertThatThrownBy(() -> process(line(ids.get(0), OrderDetailStatus.REJECTED, "단종"), line(ids.get(1), OrderDetailStatus.REJECTED, blank)))
                    .extracting("resultCode").isEqualTo("REJECT_REASON_REQUIRED");
            assertThatThrownBy(() -> process(line(ids.get(0), OrderDetailStatus.DELAYED, blank)))
                    .extracting("resultCode").isEqualTo("HOLD_REASON_REQUIRED");
        }
        assertThatThrownBy(() -> process(line(ids.get(0), OrderDetailStatus.REJECTED, "가".repeat(201))))
                .extracting("resultCode").isEqualTo("REJECT_REASON_REQUIRED");
        assertOrderUntouched(OrderStatus.ORDERED);
        assertThat(statuses()).containsOnly(OrderDetailStatus.WAITING);
    }

    @Test
    @DisplayName("[대기] 사유를 남기고 본사 승인 대기 그대로다. 사유를 고칠 수 있고, 한꺼번에 승인되지 않으며, 전체 반려하면 전액 환불된다")
    void hold_keepsOrderWaiting_thenFullReject() {
        List<Long> ids = detailIds();
        process(line(ids.get(2), OrderDetailStatus.DELAYED, "다음 주 입고"));
        process(line(ids.get(2), OrderDetailStatus.DELAYED, "금요일 입고"));

        assertOrderUntouched(OrderStatus.ORDERED);
        assertThat(reasons()).containsExactly(null, null, "금요일 입고");
        assertThat(orderAdmService.bulkApproveOrders(bulk(), admin.getId()).getFailureCount()).isEqualTo(1);
        assertOrderUntouched(OrderStatus.ORDERED);

        orderAdmService.rejectOrder(order.getId(), admin.getId(), reason("공급 중단"));
        assertThat(statuses()).containsOnly(OrderDetailStatus.REJECTED);
        assertThat(reasons()).containsOnlyNulls();   // 대기 사유가 반려 사유처럼 남지 않는다
        assertThat(refunds()).containsExactly(ORDER_TOTAL);
    }

    @Test
    @DisplayName("[골라서 처리] 고른 품목만 승인하고 나머지는 사유와 함께 반려한다. 반려한 만큼만 환불되고 다시 처리할 수 없다")
    void pickedItems_approveAndReject() {
        List<Long> ids = detailIds();
        process(line(ids.get(1), OrderDetailStatus.APPROVED, null), line(ids.get(0), OrderDetailStatus.APPROVED, null));
        assertThat(stockOf(itemA)).isEqualTo(STOCK_A - QTY_A);
        assertThat(stockOf(itemB)).isEqualTo(STOCK_B - QTY_B);
        assertThat(orderStatus()).isEqualTo(OrderStatus.PARTIAL);
        verify(deliveryService, never()).createDeliveryIfAbsentForCompletedOrder(any());   // 아직 정하지 않은 품목이 있다

        process(line(ids.get(2), OrderDetailStatus.REJECTED, "  재고 없음 "));
        assertThat(reasons()).containsExactly(null, null, "재고 없음");
        assertThat(refunds()).containsExactly(PRICE * QTY_C);
        assertThat(stockOf(itemC)).isEqualTo(STOCK_C);
        verify(deliveryService).createDeliveryIfAbsentForCompletedOrder(any());
        assertThatThrownBy(() -> process(line(ids.get(2), OrderDetailStatus.APPROVED, null)))
                .extracting("resultCode").isEqualTo("ALREADY_PROCESSED_DETAIL");
    }

    @Test
    @DisplayName("[골라서 처리] 고른 품목 하나가 재고 부족이면 나머지도 그대로다. 같은 품목을 두 번 보내도 거절한다")
    void pickedItems_oneShort_nothingChanges() {
        List<Long> ids = detailIds();
        assertThatThrownBy(() -> process(line(ids.get(0), OrderDetailStatus.APPROVED, null), line(ids.get(2), OrderDetailStatus.APPROVED, null)))
                .hasMessageContaining(itemC.getName()).extracting("resultCode").isEqualTo("STOCK_SHORTAGE");
        assertThatThrownBy(() -> process(line(ids.get(0), OrderDetailStatus.REJECTED, "단종"), line(ids.get(0), OrderDetailStatus.REJECTED, "단종")))
                .isInstanceOf(InoutException.class);
        assertOrderUntouched(OrderStatus.ORDERED);
        assertThat(statuses()).containsOnly(OrderDetailStatus.WAITING);
    }

    @Test
    @DisplayName("[모두 품목별 반려] 발주도 반려가 되고 품목 사유가 발주의 반려 사유로 모인다")
    void allItemsRejected_reasonsJoined() {
        List<Long> ids = detailIds();
        process(line(ids.get(0), OrderDetailStatus.REJECTED, "단종"), line(ids.get(1), OrderDetailStatus.REJECTED, "단종"), line(ids.get(2), OrderDetailStatus.REJECTED, "재고 없음"));
        assertThat(orderStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(orderRequestRepository.findById(order.getId()).orElseThrow().getRejectReason()).isEqualTo("단종 / 재고 없음");
        assertThat(refunds().stream().mapToLong(Long::longValue).sum()).isEqualTo(ORDER_TOTAL);
    }

    @Test
    @DisplayName("[취소된 발주] 이미 환불된 발주는 품목이 대기 중이어도 승인하거나 다시 환불하지 않는다")
    void cancelledOrder_itemsLocked() {
        markOrder(OrderStatus.CANCELLED, OrderDetailStatus.WAITING);
        Long first = detailIds().get(0);
        for (OrderDetailStatus target : List.of(OrderDetailStatus.APPROVED, OrderDetailStatus.REJECTED)) {
            assertThatThrownBy(() -> process(line(first, target, "사유")))
                    .extracting("resultCode").isEqualTo("INVALID_ORDER_STATUS");
        }
        assertOrderUntouched(OrderStatus.CANCELLED);
    }

    /** 점주가 A 2→3, B 3→2로 바꾼다. 단가가 같아 합계 금액은 그대로다 */
    private void ownerSwapsQuantities() {
        List<Long> ids = detailIds();
        orderChangeService.changeQuantities(employee.getId(), order.getId(), List.of(
                new OrderChangeService.LineQuantity(ids.get(0), QTY_A + 1),
                new OrderChangeService.LineQuantity(ids.get(1), QTY_B - 1),
                new OrderChangeService.LineQuantity(ids.get(2), QTY_C)));
    }

    @Test
    @DisplayName("[그사이 수량 변경] 합계가 같아도 본사가 본 수량과 다르면 승인·반려·품목 처리·일괄 승인을 모두 막는다")
    void ownerChangedQuantities_everyHqDecisionRefused() {
        String seen = key();
        Long first = detailIds().get(0);
        ownerSwapsQuantities();
        assertThat(orderAdmService.getOrderDetail(order.getId()).getTotalPrice()).isEqualTo(ORDER_TOTAL);

        for (String stale : new String[] {seen, null, ""}) {   // 값을 빼고 보내도 검사를 건너뛰지 않는다
            assertThatThrownBy(() -> orderAdmService.approveOrder(order.getId(), admin.getId(), new OrderApproveRequest(stale)))
                    .extracting("resultCode").isEqualTo("ORDER_CHANGED");
            assertThatThrownBy(() -> orderAdmService.rejectOrder(order.getId(), admin.getId(),
                    com.jstudy.inout.order.dto.OrderRejectRequest.builder().reason("공급 중단").quantityKey(stale).build()))
                    .extracting("resultCode").isEqualTo("ORDER_CHANGED");
            for (OrderDetailStatus target : List.of(OrderDetailStatus.APPROVED, OrderDetailStatus.REJECTED, OrderDetailStatus.DELAYED)) {
                assertThatThrownBy(() -> orderAdmService.processOrderItems(order.getId(),
                        new com.jstudy.inout.order.dto.OrderProcessRequest(List.of(line(first, target, "사유")), stale), admin.getId()))
                        .extracting("resultCode").isEqualTo("ORDER_CHANGED");
            }
            BulkOrderResponse result = orderAdmService.bulkApproveOrders(
                    new BulkOrderRequest(List.of(new BulkOrderRequest.Pick(order.getId(), stale))), admin.getId());
            assertThat(result.getFailures()).singleElement()
                    .satisfies(f -> assertThat(f.getReason()).contains("점주가 발주 수량을 바꿨습니다"));
            // 품목 C는 재고가 모자라다. 본 적 없는 수량으로 자동 반려·환불되어서도 안 된다
            assertThat(result.getAutoRejectCount()).isZero();
        }
        assertThatThrownBy(() -> orderAdmService.approveOrder(order.getId(), admin.getId(), null))
                .extracting("resultCode").isEqualTo("ORDER_CHANGED");

        assertOrderUntouched(OrderStatus.ORDERED);
        assertThat(statuses()).containsOnly(OrderDetailStatus.WAITING);
    }

    @Test
    @DisplayName("[그사이 수량 변경] 일괄 승인은 바뀐 발주만 빼고 나머지를 승인한다. 다시 불러온 값으로는 승인된다")
    void bulkApprove_onlyChangedOrderFails() {
        tx.executeWithoutResult(s -> itemRepository.findById(itemC.getItemId()).orElseThrow().addStock(10));
        OrderRequest other = tx.execute(s -> {
            OrderRequest o = orderRequestRepository.save(OrderRequest.builder().requestUser(employee).status(OrderStatus.ORDERED)
                    .totalPrice(PRICE).requestDate(LocalDateTime.now()).receiverName("수령인").receiverPhone("010-0000-0000")
                    .destinationAddress("서울시 테스트구 1번지").build());
            orderDetailRepository.save(OrderDetail.builder().orderRequest(o).item(itemA).requestQuantity(1)
                    .itemPriceSnapshot(PRICE).status(OrderDetailStatus.WAITING).build());
            return o;
        });
        try {
            BulkOrderRequest seen = new BulkOrderRequest(List.of(new BulkOrderRequest.Pick(order.getId(), key()),
                    new BulkOrderRequest.Pick(other.getId(), orderAdmService.getOrderDetail(other.getId()).getQuantityKey())));
            ownerSwapsQuantities();

            BulkOrderResponse result = orderAdmService.bulkApproveOrders(seen, admin.getId());

            assertThat(result.getSuccessCount()).isEqualTo(1);
            assertThat(result.getFailures()).singleElement().satisfies(f -> assertThat(f.getOrderId()).isEqualTo(order.getId()));
            assertThat(orderStatus()).isEqualTo(OrderStatus.ORDERED);
            assertThat(stockOf(itemA)).isEqualTo(STOCK_A - 1);

            // 목록이 주는 값도 상세와 같다
            String listKey = orderAdmService.getStoreOrderPage(List.of(OrderStatus.ORDERED), "#" + order.getId(), 0, 10)
                    .getContent().get(0).getQuantityKey();
            assertThat(listKey).isEqualTo(key());
            orderAdmService.approveOrder(order.getId(), admin.getId(), new OrderApproveRequest(listKey));
            assertThat(orderStatus()).isEqualTo(OrderStatus.APPROVED);
            assertThat(stockOf(itemA)).isEqualTo(STOCK_A - 1 - (QTY_A + 1));
        } finally {
            tx.executeWithoutResult(s -> orderRequestRepository.delete(orderRequestRepository.findByIdWithDetails(other.getId()).orElseThrow()));
        }
    }

    @Test
    @DisplayName("[반려 직전 승인·취소] 잠근 뒤 상태가 바뀌어 있으면 반려로 덮어쓰지 않는다")
    void rejectAfterApprovedOrCancelled_refused() {
        for (OrderStatus done : List.of(OrderStatus.APPROVED, OrderStatus.CANCELLED)) {
            markOrder(done, OrderDetailStatus.WAITING);
            assertThatThrownBy(() -> orderApprovalTxService.processSingleOrderRejection(order.getId(), admin.getId(), "반려", key()))
                    .extracting("resultCode").isEqualTo("INVALID_ORDER_STATUS");
            assertOrderUntouched(done);
        }
    }

    private com.jstudy.inout.order.dto.OrderRejectRequest reason(String reason) {
        return com.jstudy.inout.order.dto.OrderRejectRequest.builder().reason(reason).quantityKey(key()).build();
    }

    private static com.jstudy.inout.order.dto.OrderProcessRequest.ItemStatusUpdate line(Long id, OrderDetailStatus status, String reason) {
        return new com.jstudy.inout.order.dto.OrderProcessRequest.ItemStatusUpdate(id, status, reason);
    }

    private void process(com.jstudy.inout.order.dto.OrderProcessRequest.ItemStatusUpdate... lines) {
        orderAdmService.processOrderItems(order.getId(), new com.jstudy.inout.order.dto.OrderProcessRequest(List.of(lines), key()), admin.getId());
    }

    /** 저장한 순서(A·B·C)의 품목 */
    private <T> List<T> details(java.util.function.Function<OrderDetail, T> get) {
        return tx.execute(s -> orderRequestRepository.findByIdWithDetails(order.getId()).orElseThrow().getOrderDetails().stream()
                .sorted(java.util.Comparator.comparing(OrderDetail::getOrderDetailId)).map(get).collect(java.util.stream.Collectors.toList()));
    }

    private List<Long> detailIds() {
        return details(OrderDetail::getOrderDetailId);
    }

    private List<OrderDetailStatus> statuses() {
        return details(OrderDetail::getStatus);
    }

    private List<String> reasons() {
        return details(OrderDetail::getProcessReason);
    }

    private OrderStatus orderStatus() {
        return orderRequestRepository.findById(order.getId()).orElseThrow().getStatus();
    }

    private List<Long> refunds() {
        return tx.execute(s -> depositHistoryRepository
                .findByDepositAccountIdOrderByCreatedAtDesc(account.getId(), Pageable.unpaged()).getContent().stream()
                .filter(h -> h.getType() == TransactionType.REFUND).map(DepositHistory::getAmount).toList());
    }

    private void markOrder(OrderStatus status, OrderDetailStatus detailStatus) {
        tx.executeWithoutResult(s -> {
            OrderRequest o = orderRequestRepository.findByIdWithDetails(order.getId()).orElseThrow();
            o.updateStatus(status);
            o.getOrderDetails().forEach(d -> d.updateStatus(detailStatus));
        });
    }

    /** 본사 화면이 지금 열면 받는 값 */
    private String key() {
        return orderAdmService.getOrderDetail(order.getId()).getQuantityKey();
    }

    private BulkOrderRequest bulk() {
        return new BulkOrderRequest(List.of(new BulkOrderRequest.Pick(order.getId(), key())));
    }

    private void assertOrderUntouched(OrderStatus expected) {
        tx.executeWithoutResult(s -> assertThat(orderRequestRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(expected));
        assertThat(stockOf(itemA)).isEqualTo(STOCK_A);
        assertThat(stockOf(itemB)).isEqualTo(STOCK_B);
        assertThat(stockOf(itemC)).isEqualTo(STOCK_C);
        verify(deliveryService, never()).createDeliveryIfAbsentForCompletedOrder(any());
        tx.executeWithoutResult(s -> assertThat(depositHistoryRepository
                .findByDepositAccountIdOrderByCreatedAtDesc(account.getId(), Pageable.unpaged()).getContent())
                .as("환불·차감 이력이 새로 생기지 않아야 한다").isEmpty());
    }

    private int stockOf(Item item) {
        return itemRepository.findById(item.getItemId()).orElseThrow().getCurrentStock();
    }

    private User user(String emailPrefix, String name) {
        return User.builder()
                .email(emailPrefix + "@inout-test.com")
                .password("encoded")
                .name(name)
                .phone("010-1111-2222")
                .birthday(LocalDate.of(1990, 1, 1))
                .store(store)
                .build();
    }

    private Item item(String name, int stock) {
        return Item.builder()
                .name("부분차감상품-" + name)
                .category(category)
                .unitPrice(PRICE)
                .currentStock(stock)
                .minStockLevel(0)
                .deleted(false)
                .build();
    }

    private OrderDetail detail(Item item, int quantity) {
        return OrderDetail.builder()
                .orderRequest(order)
                .item(item)
                .requestQuantity(quantity)
                .itemPriceSnapshot(PRICE)
                .build();
    }
}
