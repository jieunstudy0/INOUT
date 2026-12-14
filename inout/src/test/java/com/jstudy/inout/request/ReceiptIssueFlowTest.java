package com.jstudy.inout.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ConfirmLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.Detail;
import com.jstudy.inout.request.dto.ChangeRequestDtos.IssueLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReceiptForm;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReceiptLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.WrongItemQuantity;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.request.entity.IssueStoreStock;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.request.service.DeliveryIssueService;
import com.jstudy.inout.request.service.ReceiptIssueService;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StockReceivingHistoryRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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
 * 수령 확인과 이상 신고를 한 번에 남기고, 수령 확인이 빠진 신고는 본사가 요청하거나 대신 수령한다.
 * 발주는 A 10개, B 5개. C는 주문하지 않은 상품
 */
@SpringBootTest
@ActiveProfiles("test")
class ReceiptIssueFlowTest {

    @MockBean private MailComponent mailComponent;
    @MockBean private Notifier notifier;

    @Autowired private ReceiptIssueService service;
    @Autowired private ChangeRequestService requestService;
    @Autowired private DeliveryIssueService issueService;
    @Autowired private ChangeRequestRepository requestRepository;
    @Autowired private StockUsageHistoryRepository usageHistoryRepository;
    @Autowired private StockReceivingHistoryRepository receivingHistoryRepository;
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
    private Item a;
    private Item b;
    private Item c;
    private OrderRequest order;

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository, deliveryRepository);
        store = f.store("수령신고매장");
        employee = f.user(store, "receipt-emp");
        admin = f.user(null, "receipt-admin");
        a = f.item("A", 100);
        b = f.item("B", 100);
        c = f.item("C", 100);
        order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a, b), List.of(10, 5));
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> {
            requestRepository.deleteAll(reports());
            for (Item i : List.of(a, b, c)) {
                usageHistoryRepository.deleteAll(usageHistoryRepository.findAllByItem_ItemId(i.getItemId()));
                receivingHistoryRepository.deleteAll(receivingHistoryRepository.findAllByItem_ItemId(i.getItemId()));
            }
        });
        f.cleanUp();
    }

    // ── 매장 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("모두 정상이면 수령 확인만 되고 신고는 생기지 않는다")
    void allGood() {
        assertThat(receive(line(0, 10, 0), line(1, 5, 0))).isEmpty();

        assertStoreQty(a, 10);
        assertStoreQty(b, 5);
        assertThat(reports()).isEmpty();
        verify(notifier, never()).send(any(), anyString(), anyString(), any(), any(Target[].class));
    }

    @Test
    @DisplayName("A 10개 중 정상 7·파손 2·덜 옴 1 → 정상만 매장 재고에 들어가고, 부족과 파손이 따로 신고되어 본사가 바로 처리할 수 있다")
    void shortageAndDamaged() {
        List<Long> ids = receive(line(0, 7, 2), line(1, 5, 0));

        assertStoreQty(a, 7);
        assertThat(ids).hasSize(2);
        Long shortage = ids.get(0);
        Long damaged = ids.get(1);
        assertThat(detail(shortage).request().getIssueType()).isEqualTo(DeliveryIssueType.SHORTAGE);
        assertThat(line(shortage, 0).getReportedQty()).isEqualTo(1);
        assertThat(line(shortage, 1).getReportedQty()).isNull();
        assertThat(detail(damaged).request().getIssueType()).isEqualTo(DeliveryIssueType.DAMAGED);
        assertThat(line(damaged, 0).getReportedQty()).isEqualTo(2);
        assertThat(detail(damaged).request().getContent()).contains("2개 파손").contains("메모");
        verify(notifier, times(2)).send(eq(NotificationType.CHANGE_REQUEST_CREATED), anyString(), anyString(), any(), any(Target.class));
        verify(notifier, never()).send(eq(NotificationType.RECEIPT_SHORTAGE), anyString(), anyString(), any(), any(Target.class));

        // 매장 재고에 들어간 적이 없으므로 본사가 확인해도 매장 재고는 그대로다
        confirm(damaged, 2, false);
        confirm(shortage, 1, true);
        assertStoreQty(a, 7);
        assertThat(f.hqStockOf(a)).isEqualTo(101);
        assertThat(line(damaged, 0).getRemainingShortQty()).isEqualTo(3);
    }

    @Test
    @DisplayName("잘못 온 상품이 있으면 못 받은 품목을 오배송 신고 하나에 함께 적는다")
    void wrongItem() {
        List<Long> ids = service.receive(employee.getId(), ActorRole.EMPLOYEE, order.getId(), new ReceiptForm(
                List.of(line(0, 8, 0), line(1, 5, 0)), List.of(new WrongItemQuantity(c.getItemId(), 2)), null), null).requestIds();

        assertThat(ids).hasSize(1);
        Detail d = detail(ids.get(0));
        assertThat(d.request().getIssueType()).isEqualTo(DeliveryIssueType.WRONG_ITEM);
        assertThat(d.wrong().items()).singleElement().satisfies(w -> assertThat(w.reportedQty()).isEqualTo(2));
        assertThat(line(ids.get(0), 0).getReportedQty()).isEqualTo(2);
        assertThat(storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), c.getItemId())).as("잘못 온 상품은 매장 재고가 아니다").isEmpty();
    }

    @Test
    @DisplayName("수량이 하나라도 틀리거나 다른 매장이면 수령도 신고도 남지 않는다")
    void invalid_changesNothing() {
        assertCode(() -> receive(line(0, 9, 2), line(1, 5, 0)), ErrorCode.INVALID_RECEIVED_QUANTITY);
        assertCode(() -> receive(line(0, 10, 0)), ErrorCode.INVALID_RECEIVED_QUANTITY);
        assertCode(() -> receive(line(0, 8, 1), line(0, 8, 1)), ErrorCode.INVALID_RECEIVED_QUANTITY);
        assertCode(() -> service.receive(employee.getId(), ActorRole.EMPLOYEE, order.getId(), new ReceiptForm(
                List.of(line(0, 8, 0), line(1, 5, 0)), List.of(new WrongItemQuantity(c.getItemId(), 0)), null), null), ErrorCode.INVALID_ISSUE_QUANTITY);
        User stranger = f.user(f.store("다른매장"), "receipt-other");
        assertCode(() -> service.receive(stranger.getId(), ActorRole.EMPLOYEE, order.getId(), new ReceiptForm(
                List.of(line(0, 8, 2), line(1, 5, 0)), List.of(), null), null), ErrorCode.CROSS_STORE_FORBIDDEN);
        assertCode(() -> service.getReceipt(stranger.getId(), order.getId()), ErrorCode.DELIVERY_NOT_FOUND);

        assertThat(reports()).isEmpty();
        assertThat(f.deliveryOf(order).isReceived()).isFalse();
        assertThat(storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), a.getItemId())).isEmpty();
    }

    @Test
    @DisplayName("같은 수령 확인을 동시에 두 번 보내도 재고와 신고는 한 번만 남는다")
    void twiceAtOnce() {
        long ok = IntStream.range(0, 2).mapToObj(i -> CompletableFuture.supplyAsync(() -> {
            try {
                receive(line(0, 8, 2), line(1, 5, 0));
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        })).toList().stream().filter(CompletableFuture::join).count();

        assertThat(ok).isEqualTo(1);
        assertStoreQty(a, 8);
        assertThat(reports()).hasSize(1);
    }

    @Test
    @DisplayName("수령 확인 전에 보낸 신고가 있으면 새로 만들지 않고 그 신고의 수량을 고친다")
    void earlyReport_isRewritten() {
        Long early = earlyReport(DeliveryIssueType.DAMAGED, 1);
        assertThat(service.getReceipt(employee.getId(), order.getId()).reports()).singleElement()
                .satisfies(r -> assertThat(r.items()).containsExactly(new ItemQuantity(detailId(0), 1)));

        assertThat(receive(line(0, 8, 2), line(1, 4, 1))).containsExactly(early);

        assertThat(reports()).hasSize(1);
        assertThat(line(early, 0).getReportedQty()).isEqualTo(2);
        assertThat(line(early, 1).getReportedQty()).isEqualTo(1);
    }

    @Test
    @DisplayName("보충분이 또 덜 오면 열려 있는 신고에서 이어 가고, 보충분이 파손되면 새로 신고한다")
    void resend() {
        Long shortage = receive(line(0, 6, 0), line(1, 5, 0)).get(0);
        confirm(shortage, 4, false);
        issueService.resend(admin.getId(), ActorRole.ADMIN, shortage, List.of(new ItemQuantity(detailId(0), 4)));

        List<Long> ids = receive(line(0, 1, 2));   // 보충 4개 중 정상 1, 파손 2, 덜 옴 1

        assertStoreQty(a, 7);
        assertThat(ids).singleElement().satisfies(id -> {
            assertThat(detail(id).request().getIssueType()).isEqualTo(DeliveryIssueType.DAMAGED);
            assertThat(line(id, 0).getReportedQty()).isEqualTo(2);
        });
        assertThat(detail(shortage).request().getStatus()).isEqualTo(ChangeRequestStatus.IN_PROGRESS);
        assertThat(line(shortage, 0).getRemainingShortQty()).isEqualTo(3);
        verify(notifier).send(eq(NotificationType.RECEIPT_SHORTAGE), anyString(), anyString(), any(), any(Target.class));
    }

    // ── 본사 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("14일이 지나 매장이 받을 수 없는 배송의 신고도 본사가 대신 수령하면 이어서 처리할 수 있다")
    void proxy_afterWindow() {
        Long id = earlyReport(DeliveryIssueType.DAMAGED, 2);
        expireWindow();
        assertCode(() -> receive(line(0, 8, 2), line(1, 5, 0)), ErrorCode.INVALID_DELIVERY_STATUS);
        assertCode(() -> service.askReceipt(admin.getId(), ActorRole.ADMIN, id), ErrorCode.INVALID_DELIVERY_STATUS);
        assertCode(() -> confirm(id, 2, false), ErrorCode.INVALID_DELIVERY_STATUS);
        assertThat(detail(id).order().isReceiptPending()).isFalse();

        proxy(id, 8, 5);

        assertStoreQty(a, 8);
        assertStoreQty(b, 5);
        assertThat(detail(id).logs()).singleElement().satisfies(l -> assertThat(l.message()).startsWith("매장 대신 수령 처리했습니다"));
        confirm(id, 2, false);
        assertStoreQty(a, 8);
        assertThat(line(id, 0).getRemainingShortQty()).isEqualTo(2);
        assertCode(() -> proxy(id, 8, 5), ErrorCode.ALREADY_RECEIVED);
    }

    @Test
    @DisplayName("대신 수령은 본사만, 모든 품목을 발주 수량 이하로 적었을 때만 된다")
    void proxy_validation() {
        Long id = earlyReport(DeliveryIssueType.SHORTAGE, 2);
        for (ActorRole role : List.of(ActorRole.EMPLOYEE, ActorRole.OWNER)) {
            assertCode(() -> service.receiveForStore(employee.getId(), role, id, List.of(new ItemQuantity(detailId(0), 8))), ErrorCode.FORBIDDEN);
            assertCode(() -> service.askReceipt(employee.getId(), role, id), ErrorCode.FORBIDDEN);
        }
        assertCode(() -> proxy(id, 11, 5), ErrorCode.INVALID_RECEIVED_QUANTITY);
        assertCode(() -> service.receiveForStore(admin.getId(), ActorRole.ADMIN, id, List.of(new ItemQuantity(detailId(0), 8))),
                ErrorCode.INVALID_RECEIVED_QUANTITY);
        assertThat(f.deliveryOf(order).isReceived()).isFalse();
        assertThat(storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), a.getItemId())).isEmpty();
    }

    @Test
    @DisplayName("수령 확인 요청은 그 발주의 수령 확인 화면으로 가는 알림을 보내고, 하루에 한 번만 된다")
    void ask_oncePerDay() {
        Long id = earlyReport(DeliveryIssueType.SHORTAGE, 2);

        service.askReceipt(admin.getId(), ActorRole.ADMIN, id);

        ArgumentCaptor<Target> targets = ArgumentCaptor.forClass(Target.class);
        verify(notifier).send(eq(NotificationType.CHANGE_REQUEST_UPDATED), anyString(), anyString(), any(), targets.capture(), targets.capture());
        assertThat(targets.getAllValues()).extracting(Target::link)
                .containsExactly("/owner/receipts/" + order.getId(), "/emp/receipts/" + order.getId());
        assertCode(() -> service.askReceipt(admin.getId(), ActorRole.ADMIN, id), ErrorCode.INVALID_REQUEST_STATUS);
    }

    // ──────────────────────────────────────────────────────────────────

    private List<Long> receive(ReceiptLine... lines) {
        return service.receive(employee.getId(), ActorRole.EMPLOYEE, order.getId(), new ReceiptForm(List.of(lines), List.of(), "메모"), null).requestIds();
    }

    private void proxy(Long id, int qtyA, int qtyB) {
        service.receiveForStore(admin.getId(), ActorRole.ADMIN, id,
                List.of(new ItemQuantity(detailId(0), qtyA), new ItemQuantity(detailId(1), qtyB)));
    }

    private void confirm(Long id, int qtyA, boolean backToHq) {
        issueService.confirm(admin.getId(), ActorRole.ADMIN, id,
                List.of(new ConfirmLine(detailId(0), qtyA, IssueStoreStock.NOT_COUNTED, backToHq)), List.of());
    }

    /** 예전처럼 수령 확인 없이 들어온 신고 (지금은 화면에서 만들 수 없다) */
    private Long earlyReport(DeliveryIssueType type, int qtyA) {
        return f.tx.execute(t -> {
            ChangeRequest r = ChangeRequest.builder().store(store).requester(employee).category(ChangeRequestCategory.DELIVERY_ISSUE)
                    .issueType(type).refType(ChangeRequestRefType.ORDER).refId(order.getId()).refLabel("발주").title("먼저 보낸 신고").content("내용").build();
            r.addItem(orderDetailRepository.findById(detailId(0)).orElseThrow(), qtyA);
            return requestRepository.save(r).getId();
        });
    }

    private void expireWindow() {
        f.tx.executeWithoutResult(t -> deliveryRepository.findByOrderRequest_Id(order.getId()).orElseThrow()
                .completeDelivery(LocalDateTime.now().minusDays(15)));
    }

    private ReceiptLine line(int index, int good, int damaged) {
        return new ReceiptLine(detailId(index), good, damaged);
    }

    private Long detailId(int index) {
        List<OrderDetail> details = f.detailsOf(order);
        return details.get(index).getOrderDetailId();
    }

    private Detail detail(Long id) {
        return requestService.getDetail(admin.getId(), ActorRole.ADMIN, id);
    }

    private IssueLine line(Long id, int index) {
        return detail(id).order().getLines().get(index);
    }

    private List<ChangeRequest> reports() {
        return requestRepository.findAll().stream().filter(r -> order.getId().equals(r.getRefId())
                && r.getRefType() == ChangeRequestRefType.ORDER).toList();
    }

    private void assertStoreQty(Item item, int expected) {
        StoreStock stock = storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), item.getItemId()).orElseThrow();
        assertThat(f.qtyOf(stock)).as("매장 재고").isEqualTo(expected);
    }

    private static void assertCode(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).extracting("code").isEqualTo(code);
    }
}
