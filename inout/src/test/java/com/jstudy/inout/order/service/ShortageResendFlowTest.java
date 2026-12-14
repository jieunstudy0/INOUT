package com.jstudy.inout.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Kind;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.PendingReceipt;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveLine;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveRequest;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.service.StoreReceiptService;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 덜 받은 수령 확인 → 본사 알림 → 본사 부족분 보충 발송(본사 재고 차감) → 매장 보충분 수령(매장 재고 증가).
 * 돈·재고 규칙: 하나라도 틀리면 아무것도 바뀌지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
class ShortageResendFlowTest {

    @MockBean private MailComponent mailComponent;
    @MockBean private Notifier notifier;

    @Autowired private ShortageResendService resendService;
    @Autowired private StoreReceiptService receiptService;
    @Autowired private StockUsageHistoryRepository usageHistoryRepository;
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
    private User employee;
    private User admin;
    private final List<Item> items = new ArrayList<>();

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        store = f.store("보충매장");
        employee = f.user(store, "resend-emp");
        admin = f.user(null, "resend-admin");
    }

    @AfterEach
    void tearDown() {
        // 보충 발송이 남긴 본사 재고 사용 이력은 fixture가 모르니 먼저 지운다
        f.tx.executeWithoutResult(t -> items.forEach(i ->
                usageHistoryRepository.deleteAll(usageHistoryRepository.findAllByItem_ItemId(i.getItemId()))));
        f.cleanUp();
    }

    @Test
    @DisplayName("덜 받으면 본사에 알림이 가고(그 발주의 [수령 확인]으로), 다 받으면 알림이 없다")
    void shortReceipt_notifiesHq() {
        Item a = item("알림A", 100);
        OrderRequest shortOrder = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a), List.of(6));
        OrderRequest fullOrder = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a), List.of(3));

        receive(shortOrder, 4);

        ArgumentCaptor<Target> target = ArgumentCaptor.forClass(Target.class);
        verify(notifier).send(eq(NotificationType.RECEIPT_SHORTAGE), anyString(), anyString(), eq(employee.getId()), target.capture());
        assertThat(target.getValue().kind()).isEqualTo(Kind.ADMINS);
        assertThat(target.getValue().link()).isEqualTo("/admin/receipts?orderId=" + shortOrder.getId());

        clearInvocations(notifier);
        receive(fullOrder, 3);
        verify(notifier, never()).send(eq(NotificationType.RECEIPT_SHORTAGE), anyString(), anyString(), any(), any(Target[].class));
    }

    @Test
    @DisplayName("보충 발송: 본사 재고에서 빠지고, 매장이 보충분을 받으면 매장 재고가 늘고 받은 수량이 채워진다")
    void resend_thenReceive_fillsStoreStock() {
        Item a = item("보충A", 100);
        Item b = item("보충B", 100);
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a, b), List.of(6, 5));
        List<OrderDetail> d = f.detailsOf(order);
        receive(order, 4, 5);   // A 2개 부족

        int sent = resendService.resend(order.getId(), admin.getId(), Map.of(d.get(0).getOrderDetailId(), 2));

        assertThat(sent).isEqualTo(1);
        assertThat(f.hqStockOf(a)).as("보충분만큼 본사 재고가 줄어든다").isEqualTo(98);
        assertThat(f.hqStockOf(b)).isEqualTo(100);
        assertThat(f.deliveryOf(order).isResendPending()).isTrue();
        verify(notifier).send(eq(NotificationType.SHORTAGE_RESENT), anyString(), anyString(), eq(admin.getId()), any(Target[].class));

        // 매장 수령 확인 목록에 보충분이 다시 뜬다: 보충 중인 품목만, 보충 수량으로
        PendingReceipt pending = receiptService.getPendingReceipts(employee.getId()).stream()
                .filter(r -> r.getOrderId().equals(order.getId())).findFirst().orElseThrow();
        assertThat(pending.isResend()).isTrue();
        assertThat(pending.getLines()).singleElement()
                .satisfies(l -> {
                    assertThat(l.getOrderDetailId()).isEqualTo(d.get(0).getOrderDetailId());
                    assertThat(l.getOrderedQty()).isEqualTo(2);
                });

        StoreStock stockA = storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), a.getItemId()).orElseThrow();
        clearInvocations(notifier);
        receiptService.receive(employee.getId(), order.getId(),
                new ReceiveRequest(List.of(new ReceiveLine(d.get(0).getOrderDetailId(), 2))));

        assertThat(f.qtyOf(stockA)).as("처음 4 + 보충 2").isEqualTo(6);
        assertThat(f.detailsOf(order).get(0).getReceivedQuantity()).isEqualTo(6);
        assertThat(f.detailsOf(order).get(0).remainingShortage()).isZero();
        assertThat(f.deliveryOf(order).isResendPending()).isFalse();
        verify(notifier, never()).send(eq(NotificationType.RECEIPT_SHORTAGE), anyString(), anyString(), any(), any(Target[].class));
    }

    @Test
    @DisplayName("보충분도 덜 오면 그만큼 다시 부족으로 남고 본사에 알리며, 다시 보충 발송할 수 있다")
    void resend_partiallyReceived_canResendAgain() {
        Item a = item("재보충", 100);
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a), List.of(6));
        Long detailId = f.detailsOf(order).get(0).getOrderDetailId();
        receive(order, 2);   // 4개 부족
        resendService.resend(order.getId(), admin.getId(), Map.of(detailId, 4));
        clearInvocations(notifier);

        receiptService.receive(employee.getId(), order.getId(), new ReceiveRequest(List.of(new ReceiveLine(detailId, 3))));

        assertThat(f.detailsOf(order).get(0).getReceivedQuantity()).isEqualTo(5);
        assertThat(f.detailsOf(order).get(0).remainingShortage()).isEqualTo(1);
        verify(notifier).send(eq(NotificationType.RECEIPT_SHORTAGE), anyString(), anyString(), any(), any(Target[].class));

        resendService.resend(order.getId(), admin.getId(), Map.of(detailId, 1));
        assertThat(f.hqStockOf(a)).as("4 + 1 보충").isEqualTo(95);
        assertThat(f.detailsOf(order).get(0).getResentQuantity()).isEqualTo(5);
    }

    @Test
    @DisplayName("남은 부족보다 많이 보내면 INVALID_RESEND_QUANTITY이고 아무것도 바뀌지 않는다")
    void resend_moreThanShortage_rejected() {
        Item a = item("초과", 100);
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a), List.of(6));
        Long detailId = f.detailsOf(order).get(0).getOrderDetailId();
        receive(order, 4);

        assertThatThrownBy(() -> resendService.resend(order.getId(), admin.getId(), Map.of(detailId, 3)))
                .extracting("code").isEqualTo(ErrorCode.INVALID_RESEND_QUANTITY);
        assertThat(f.hqStockOf(a)).isEqualTo(100);
        assertThat(f.deliveryOf(order).isResendPending()).isFalse();
    }

    @Test
    @DisplayName("본사 재고가 모자란 품목이 하나라도 있으면 STOCK_SHORTAGE이고 다른 품목도 빠지지 않는다")
    void resend_notEnoughHqStock_nothingApplied() {
        Item enough = item("넉넉", 100);
        Item scarce = item("모자람", 1);
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(enough, scarce), List.of(5, 5));
        List<OrderDetail> d = f.detailsOf(order);
        receive(order, 3, 2);

        assertThatThrownBy(() -> resendService.resend(order.getId(), admin.getId(),
                Map.of(d.get(0).getOrderDetailId(), 2, d.get(1).getOrderDetailId(), 3)))
                .extracting("code").isEqualTo(ErrorCode.STOCK_SHORTAGE);
        assertThat(f.hqStockOf(enough)).isEqualTo(100);
        assertThat(f.hqStockOf(scarce)).isEqualTo(1);
        assertThat(f.detailsOf(order)).allSatisfy(od -> assertThat(od.resendPending()).isZero());
    }

    @Test
    @DisplayName("보충분을 매장이 받기 전에는 다시 보낼 수 없고(RESEND_IN_PROGRESS), 수령 확인 전에도 보낼 수 없다")
    void resend_guards() {
        Item a = item("가드", 100);
        OrderRequest notReceived = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a), List.of(6));
        Long nrDetail = f.detailsOf(notReceived).get(0).getOrderDetailId();
        assertThatThrownBy(() -> resendService.resend(notReceived.getId(), admin.getId(), Map.of(nrDetail, 1)))
                .extracting("code").isEqualTo(ErrorCode.INVALID_DELIVERY_STATUS);

        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a), List.of(6));
        Long detailId = f.detailsOf(order).get(0).getOrderDetailId();
        receive(order, 3);
        resendService.resend(order.getId(), admin.getId(), Map.of(detailId, 1));

        assertThatThrownBy(() -> resendService.resend(order.getId(), admin.getId(), Map.of(detailId, 1)))
                .extracting("code").isEqualTo(ErrorCode.RESEND_IN_PROGRESS);
        assertThat(f.hqStockOf(a)).isEqualTo(99);
    }

    @Test
    @DisplayName("보충분 수령에서 보충 수량보다 많이 적으면 거절되고 매장 재고는 그대로다")
    void resendReceipt_overQuantity_rejected() {
        Item a = item("보충초과", 100);
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a), List.of(6));
        Long detailId = f.detailsOf(order).get(0).getOrderDetailId();
        receive(order, 4);
        resendService.resend(order.getId(), admin.getId(), Map.of(detailId, 2));
        StoreStock stockA = storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), a.getItemId()).orElseThrow();

        assertThatThrownBy(() -> receiptService.receive(employee.getId(), order.getId(),
                new ReceiveRequest(List.of(new ReceiveLine(detailId, 3)))))
                .extracting("code").isEqualTo(ErrorCode.INVALID_RECEIVED_QUANTITY);
        assertThat(f.qtyOf(stockA)).isEqualTo(4);
        assertThat(f.deliveryOf(order).isResendPending()).isTrue();
    }

    private Item item(String name, int hqStock) {
        Item item = f.item(name, hqStock);
        items.add(item);
        return item;
    }

    /** 처음 수령 확인: received[i] = i번째 품목(상세 id 순)의 받은 수량 */
    private void receive(OrderRequest order, int... received) {
        List<OrderDetail> details = f.detailsOf(order);
        List<ReceiveLine> lines = new ArrayList<>();
        for (int i = 0; i < received.length; i++) {
            lines.add(new ReceiveLine(details.get(i).getOrderDetailId(), received[i]));
        }
        receiptService.receive(employee.getId(), order.getId(), new ReceiveRequest(lines));
        storeStockRepository.findAllByStoreWithItem(store.getId()).forEach(f::track);
    }
}
