package com.jstudy.inout.request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.delivery.service.DeliveryViewService;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReturnLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.WrongItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ConfirmLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.Detail;
import com.jstudy.inout.request.dto.ChangeRequestDtos.IssueLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.StatusRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.request.entity.IssueStoreStock;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.request.service.DeliveryIssueService;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveLine;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveRequest;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StockReceivingHistoryRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.service.StoreReceiptService;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.util.ArrayList;
import java.util.List;
import com.jstudy.inout.request.dto.StoreRequestView;
import com.jstudy.inout.request.entity.RequestStep;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.Response;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 발주의 수량 부족·파손 신고 → 본사 확인(재고 반영) → 다시 보내기·환불 → 자동 완료.
 * 재고는 물건이 있는 곳에 맞게 한 번만 바뀌고, 하나라도 틀리면 아무것도 바뀌지 않는다.
 * 발주 단가는 모두 1,000원 (StoreStockFixture)
 */
@SpringBootTest
@ActiveProfiles("test")
class DeliveryIssueFlowTest {

    @MockBean private MailComponent mailComponent;
    @MockBean private Notifier notifier;

    @Autowired private ChangeRequestService requestService;
    @Autowired private DeliveryIssueService issueService;
    @Autowired private com.jstudy.inout.payment.service.DepositHistoryDetailService historyDetailService;
    @Autowired private StoreReceiptService receiptService;
    @Autowired private DeliveryViewService deliveryViewService;
    @Autowired private ChangeRequestRepository requestRepository;
    @Autowired private DepositAccountRepository accountRepository;
    @Autowired private DepositHistoryRepository depositHistoryRepository;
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
    private OrderRequest order;
    private final List<Long> requestIds = new ArrayList<>();
    private final List<Item> wrongItems = new ArrayList<>();

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository, deliveryRepository);
        store = f.store("이상신고매장");
        employee = f.user(store, "issue-emp");
        admin = f.user(null, "issue-admin");
        a = f.item("A", 100);
        b = f.item("B", 100);
        order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a, b), List.of(10, 5));
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> {
            requestRepository.deleteAllById(requestIds);
            wrongItems.addAll(List.of(a, b));
            for (Item i : wrongItems) {
                usageHistoryRepository.deleteAll(usageHistoryRepository.findAllByItem_ItemId(i.getItemId()));
                receivingHistoryRepository.deleteAll(receivingHistoryRepository.findAllByItem_ItemId(i.getItemId()));
            }
            accountRepository.findByStoreId(store.getId()).ifPresent(account -> {
                depositHistoryRepository.deleteAll(depositHistoryRepository
                        .findByDepositAccountIdOrderByCreatedAtDesc(account.getId(), PageRequest.of(0, 100)).getContent());
                accountRepository.delete(account);
            });
        });
        f.cleanUp();
    }

    // ── 신고 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("신고에는 그 발주의 품목과 1 ~ 발주 수량이 있어야 하고, 신고만으로는 재고가 바뀌지 않는다")
    void report_needsItems() {
        receive(8, 5);
        OrderRequest other = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a), List.of(1));
        Long foreign = f.detailsOf(other).get(0).getOrderDetailId();
        for (List<ItemQuantity> bad : List.of(List.<ItemQuantity>of(), List.of(qty(0, 0)), List.of(qty(0, 11)),
                List.of(qty(0, 1), qty(0, 1)), List.of(new ItemQuantity(foreign, 1)))) {
            assertCode(() -> report(DeliveryIssueType.SHORTAGE, bad.toArray(new ItemQuantity[0])), ErrorCode.INVALID_ISSUE_QUANTITY);
        }

        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));

        assertStock(a, 100, 8);
        assertThat(line(id, 0).getReportedQty()).isEqualTo(2);
        assertThat(line(id, 1).getReportedQty()).isNull();
        ArgumentCaptor<Target> target = ArgumentCaptor.forClass(Target.class);
        verify(notifier).send(eq(NotificationType.CHANGE_REQUEST_CREATED), anyString(), anyString(), any(), target.capture());
        assertThat(target.getValue().link()).as("알림을 누르면 그 신고의 상세로 간다").isEqualTo("/admin/requests/" + id);
    }

    @Test
    @DisplayName("재고 수량은 본사에만 보이고, 본사가 아니면 처리할 수 없다")
    void onlyHq() {
        receive(8, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));

        assertThat(line(id, 0).getHqStock()).isEqualTo(100);
        IssueLine mine = requestService.getDetail(employee.getId(), ActorRole.EMPLOYEE, id).order().getLines().get(0);
        assertThat(mine.getHqStock()).isNull();
        assertThat(mine.getStoreStock()).isNull();
        for (ActorRole role : List.of(ActorRole.EMPLOYEE, ActorRole.OWNER)) {
            assertCode(() -> issueService.confirm(employee.getId(), role, id, List.of(ok(0, 2, IssueStoreStock.NOT_COUNTED, false)), List.of()), ErrorCode.FORBIDDEN);
            assertCode(() -> issueService.resend(employee.getId(), role, id, List.of(qty(0, 1))), ErrorCode.FORBIDDEN);
            assertCode(() -> issueService.refund(employee.getId(), role, id, List.of(qty(0, 1))), ErrorCode.FORBIDDEN);
        }
    }

    // ── 수량 부족 ─────────────────────────────────────────────────────

    @Test
    @DisplayName("수량 부족: 창고에 남아 있던 2개를 본사 재고로 되돌리고 다시 보내면, 매장이 받을 때 매장 재고가 늘고 신고가 완료된다")
    void shortage_backToHq_resend_autoDone() {
        receive(8, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));

        confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, true));
        assertStock(a, 102, 8);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.IN_PROGRESS);

        issueService.resend(admin.getId(), ActorRole.ADMIN, id, List.of(qty(0, 2)));
        assertStock(a, 100, 8);
        assertThat(status(id)).as("매장이 받기 전에는 끝나지 않는다").isEqualTo(ChangeRequestStatus.IN_PROGRESS);

        receiveResend(0, 2);
        assertStock(a, 100, 10);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(detail(id).logs()).hasSize(3);
    }

    @Test
    @DisplayName("수량 부족: 다시 보낸 것도 덜 오면 신고가 열린 채로 남고, 남은 수량을 환불하면 완료된다")
    void shortage_shortAgain_thenRefund() {
        receive(7, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 3));
        confirm(id, ok(0, 3, IssueStoreStock.NOT_COUNTED, false));
        assertStock(a, 100, 7);   // 배송 중 분실이면 본사 재고는 그대로
        issueService.resend(admin.getId(), ActorRole.ADMIN, id, List.of(qty(0, 3)));
        receiveResend(0, 1);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.IN_PROGRESS);

        refund(id, qty(0, 2));

        assertThat(balance()).isEqualTo(2_000L);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(deliveryViewService.getStoreReceipts(order.getId(), null, true, PageRequest.of(0, 5)).getContent())
                .as("환불로 끝난 품목은 [덜 받은 것만]에 남지 않는다").isEmpty();
    }

    @Test
    @DisplayName("수량 부족인데 매장이 다 받았다고 적었으면, 확인할 때 매장 재고에서 빼고 부족으로 남긴다")
    void shortage_countedAsReceived() {
        receive(10, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        assertCode(() -> confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertStock(a, 100, 10);

        confirm(id, ok(0, 2, IssueStoreStock.IN_STOCK, true));

        assertStock(a, 102, 8);
        assertThat(line(id, 0).getReceivedQty()).isEqualTo(8);
        assertThat(line(id, 0).getRemainingShortQty()).isEqualTo(2);
    }

    @Test
    @DisplayName("같은 부족을 두 번 신고해도 본사 재고로는 한 번만 되돌린다")
    void shortage_twoReports_returnOnce() {
        receive(8, 5);
        Long first = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        Long second = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        confirm(first, ok(0, 2, IssueStoreStock.NOT_COUNTED, true));

        assertCode(() -> confirm(second, ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertStock(a, 102, 8);
    }

    // ── 파손 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("파손: 매장 재고에서만 빼고 본사 재고로 되돌리지 않는다. 일부는 다시 보내고 일부는 환불할 수 있다")
    void damaged_removeFromStore_thenSplit() {
        receive(10, 5);
        Long id = report(DeliveryIssueType.DAMAGED, qty(0, 3));

        confirm(id, ok(0, 3, IssueStoreStock.IN_STOCK, true));   // 되돌리라고 보내도 파손에서는 무시한다
        assertStock(a, 100, 7);
        assertThat(line(id, 0).getDamagedQty()).isEqualTo(3);

        refund(id, qty(0, 1));
        assertThat(balance()).isEqualTo(1_000L);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.IN_PROGRESS);
        issueService.resend(admin.getId(), ActorRole.ADMIN, id, List.of(qty(0, 2)));
        receiveResend(0, 2);

        assertStock(a, 98, 9);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.DONE);
    }

    @Test
    @DisplayName("파손: 매장이 이미 빼고 적었거나 점주가 재고를 조정했으면 매장 재고를 또 빼지 않는다")
    void damaged_notInStoreStock() {
        receive(8, 5);
        Long notCounted = report(DeliveryIssueType.DAMAGED, qty(0, 2));
        confirm(notCounted, ok(0, 2, IssueStoreStock.NOT_COUNTED, false));
        assertStock(a, 100, 8);
        assertThat(line(notCounted, 0).getRemainingShortQty()).isEqualTo(2);

        // 파손으로 확인한 2개를 부족 신고로 본사 재고에 되돌릴 수는 없다
        Long shortage = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        assertCode(() -> confirm(shortage, ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), ErrorCode.INVALID_ISSUE_QUANTITY);

        Long adjusted = report(DeliveryIssueType.DAMAGED, qty(1, 1));
        confirm(adjusted, ok(1, 1, IssueStoreStock.ADJUSTED, false));
        assertStock(b, 100, 5);
        assertThat(line(adjusted, 1).getReceivedQty()).isEqualTo(4);
        assertThat(line(adjusted, 1).getRemainingShortQty()).isEqualTo(1);
    }

    @Test
    @DisplayName("매장 재고가 모자란 품목이 하나라도 있으면 다른 품목도 바뀌지 않는다")
    void confirm_allOrNothing() {
        receive(10, 5);
        Long id = report(DeliveryIssueType.DAMAGED, qty(0, 2), qty(1, 3));
        f.setQty(storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), b.getItemId()).orElseThrow(), 1);

        assertCode(() -> confirm(id, ok(0, 2, IssueStoreStock.IN_STOCK, false), ok(1, 3, IssueStoreStock.IN_STOCK, false)),
                ErrorCode.STORE_STOCK_SHORTAGE);

        assertStock(a, 100, 10);
        assertStock(b, 100, 1);
        assertThat(line(id, 0).getReceivedQty()).isEqualTo(10);
        assertThat(detail(id).confirmed()).isFalse();
    }

    // ── 순서와 중복 ───────────────────────────────────────────────────

    @Test
    @DisplayName("수령 확인하기 전에는 신고할 수 없고, 본사가 확인하기 전에는 다시 보내거나 환불할 수 없다")
    void order_ofSteps() {
        assertCode(() -> report(DeliveryIssueType.SHORTAGE, qty(0, 2)), ErrorCode.INVALID_DELIVERY_STATUS);

        receive(8, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        assertCode(() -> refund(id, qty(0, 2)), ErrorCode.INVALID_REQUEST_STATUS);
        assertCode(() -> issueService.resend(admin.getId(), ActorRole.ADMIN, id, List.of(qty(0, 2))), ErrorCode.INVALID_REQUEST_STATUS);
        assertThat(accountRepository.findByStoreId(store.getId())).isEmpty();
    }

    @Test
    @DisplayName("확인은 한 번만, 환불은 남은 부족까지만, 확인하지 않은 품목은 환불하지 않는다")
    void noDouble() {
        receive(8, 4);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        assertCode(() -> confirm(id, ok(0, 0, null, false)), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertCode(() -> confirm(id, ok(1, 1, IssueStoreStock.NOT_COUNTED, false)), ErrorCode.INVALID_ISSUE_QUANTITY);   // 신고한 품목이 빠짐
        confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, true));
        assertCode(() -> confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), ErrorCode.ALREADY_PROCESSED);
        assertStock(a, 102, 8);

        assertCode(() -> refund(id, qty(0, 3)), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertCode(() -> refund(id, qty(0, 1), qty(0, 1)), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertCode(() -> refund(id, qty(1, 1)), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertCode(() -> requestService.changeStatus(admin.getId(), ActorRole.ADMIN, id, new StatusRequest(ChangeRequestStatus.REJECTED, "사유")),
                ErrorCode.INVALID_REQUEST_STATUS);
        refund(id, qty(0, 2));
        assertCode(() -> refund(id, qty(0, 2)), ErrorCode.ALREADY_PROCESSED);
        assertThat(balance()).isEqualTo(2_000L);
    }

    @Test
    @DisplayName("신고 환불의 예치금 거래 상세: 신고와 발주를 찾고, 본사가 부족을 확인한 품목만 짚는다")
    void refund_historyDetail() {
        receive(8, 4);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, true), ok(1, 0, null, false));
        refund(id, qty(0, 2));

        var refund = depositHistoryRepository.findAll().stream()
                .filter(h -> h.getType() == com.jstudy.inout.payment.entity.TransactionType.REFUND
                        && h.getDescription().contains("신고 #" + id + ")")).findFirst().orElseThrow();
        assertThat(refund.getRelatedOrderId()).as("새 환불은 발주 번호를 남긴다").isEqualTo(order.getId());

        var d = historyDetailService.forAdmin(refund.getId());
        assertThat(d.getSource()).isEqualTo(com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Source.DELIVERY_ISSUE);
        assertThat(d.getSummary()).contains("수량 부족");
        assertThat(d.getOrder().getId()).isEqualTo(order.getId());
        assertThat(d.getOrder().getLines()).filteredOn(l -> l.isFocus()).extracting(l -> l.getItemName())
                .as("확인 결과 문제없는 품목은 짚지 않는다").containsExactly(a.getName());
        var issue = d.getSections().stream().filter(s -> s.getTitle().equals("배송 신고")).findFirst().orElseThrow();
        assertThat(issue.getRows().get(0).getLink()).isEqualTo("/admin/requests/" + id);
        assertThat(issue.getRows()).extracting(row -> row.getValue())
                .contains("신고 2개 · 본사 확인 2개", "신고 때 고르지 않음 · 본사 확인: 문제없음");
    }

    @Test
    @DisplayName("보내는 중인 수량은 환불할 수 없다 (물건과 돈이 함께 나가지 않게)")
    void refund_notWhileResending() {
        receive(8, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, false));
        issueService.resend(admin.getId(), ActorRole.ADMIN, id, List.of(qty(0, 2)));

        assertCode(() -> refund(id, qty(0, 1)), ErrorCode.INVALID_ISSUE_QUANTITY);
    }

    @Test
    @DisplayName("품목 없이 보낸 예전 신고도 본사가 품목과 수량을 정해 처리할 수 있다")
    void oldReport_withoutItems() {
        receive(8, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        f.tx.executeWithoutResult(t -> requestRepository.findById(id).orElseThrow().getItems().clear());

        confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, false), ok(1, 0, null, false));
        refund(id, qty(0, 2));

        assertThat(status(id)).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(line(id, 0).getReportedQty()).isZero();
    }

    @Test
    @DisplayName("환불은 신고한 매장의 예치금으로만 간다: 발주한 직원이 다른 매장으로 옮겼으면 거절한다")
    void refund_onlyToReportingStore() {
        receive(8, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, false));
        Store other = f.store("옮긴매장");
        f.tx.executeWithoutResult(t -> userRepository.findById(employee.getId()).orElseThrow()
                .updateStatusAndStore(employee.getStatus(), storeRepository.findById(other.getId()).orElseThrow()));

        assertCode(() -> refund(id, qty(0, 2)), ErrorCode.STORE_REQUIRED);

        assertThat(accountRepository.findByStoreId(other.getId())).isEmpty();
        assertThat(line(id, 0).getRefundedQty()).isZero();
    }

    // ── 완료 막기 ─────────────────────────────────────────────────────

    @Test
    @DisplayName("수량을 확인하지 않았거나 부족이 남은 신고는 [완료]로 끝낼 수 없고, 문제가 없으면 반려한다")
    void done_blockedUntilSettled() {
        receive(8, 5);
        Long id = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        assertCode(() -> done(id), ErrorCode.INVALID_REQUEST_STATUS);
        confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, false));
        assertCode(() -> done(id), ErrorCode.INVALID_REQUEST_STATUS);
        issueService.resend(admin.getId(), ActorRole.ADMIN, id, List.of(qty(0, 2)));
        assertCode(() -> done(id), ErrorCode.INVALID_REQUEST_STATUS);   // 보내는 중
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.IN_PROGRESS);

        Long nothing = report(DeliveryIssueType.DAMAGED, qty(1, 1));
        requestService.changeStatus(admin.getId(), ActorRole.ADMIN, nothing, new StatusRequest(ChangeRequestStatus.REJECTED, "사진으로 확인"));
        assertThat(status(nothing)).isEqualTo(ChangeRequestStatus.REJECTED);
    }

    @Test
    @DisplayName("같은 품목을 가리키는 신고가 두 건이면 환불로 함께 완료된다")
    void refund_completesSiblings() {
        receive(8, 5);
        Long first = report(DeliveryIssueType.SHORTAGE, qty(0, 1));
        Long second = report(DeliveryIssueType.SHORTAGE, qty(0, 1));
        confirm(first, ok(0, 1, IssueStoreStock.NOT_COUNTED, false));
        confirm(second, ok(0, 1, IssueStoreStock.NOT_COUNTED, false));

        refund(first, qty(0, 2));

        assertThat(status(first)).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(status(second)).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(detail(second).logs()).hasSize(2);
    }

    // ── 오배송 ────────────────────────────────────────────────────────

    @Test
    @DisplayName("오배송: A 2개 대신 C 2개가 왔다 → 확인하면 본사 A +2, C -2. 다시 보내고 돌려받으면 C +2, 둘 다 끝나야 완료된다")
    void wrong_fullFlow() {
        Item c = f.item("C", 50);
        receive(8, 5);
        Long id = reportWrong(List.of(qty(0, 2)), wrong(c, 2));
        assertStock(a, 100, 8);
        assertThat(f.hqStockOf(c)).as("신고만으로는 바뀌지 않는다").isEqualTo(50);
        assertCode(() -> sendReturn(id), ErrorCode.INVALID_REQUEST_STATUS);   // 본사 확인 전

        confirmWrong(id, List.of(ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), wrong(c, 2));
        assertStock(a, 102, 8);
        assertThat(f.hqStockOf(c)).isEqualTo(48);

        sendReturn(id);
        assertCode(() -> sendReturn(id), ErrorCode.ALREADY_PROCESSED);
        assertThat(detail(id).wrong().note()).isEqualTo("CJ 123");
        assertThat(f.hqStockOf(c)).as("보냈다고 알린 것만으로는 바뀌지 않는다").isEqualTo(48);

        receiveReturn(id, c, 2);
        assertThat(f.hqStockOf(c)).isEqualTo(50);
        assertThat(status(id)).as("A를 아직 못 받았다").isEqualTo(ChangeRequestStatus.IN_PROGRESS);
        assertCode(() -> receiveReturn(id, c, 2), ErrorCode.INVALID_ISSUE_QUANTITY);

        issueService.resend(admin.getId(), ActorRole.ADMIN, id, List.of(qty(0, 2)));
        receiveResend(0, 2);
        assertStock(a, 100, 10);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), c.getItemId())).as("잘못 온 상품은 매장 재고가 되지 않는다").isEmpty();
    }

    @Test
    @DisplayName("오배송: 환불이 먼저 끝나도 잘못 간 상품을 정리할 때까지 열려 있고, 못 쓰는 수량은 본사 재고에 넣지 않는다")
    void wrong_refundThenPartlyRestocked() {
        Item c = f.item("C", 50);
        receive(8, 5);
        Long id = reportWrong(List.of(qty(0, 2)), wrong(c, 3));
        confirmWrong(id, List.of(ok(0, 2, IssueStoreStock.NOT_COUNTED, false)), wrong(c, 3));
        refund(id, qty(0, 2));
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.IN_PROGRESS);
        assertCode(() -> done(id), ErrorCode.INVALID_REQUEST_STATUS);

        assertCode(() -> receiveReturn(id, c, 4), ErrorCode.INVALID_ISSUE_QUANTITY);
        receiveReturn(id, c, 1);

        assertThat(f.hqStockOf(c)).isEqualTo(48);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.DONE);
    }

    @Test
    @DisplayName("오배송: 주문하지 않은 상품만 더 왔으면 못 받은 품목 없이 신고하고, 돌려받지 않기로 하면 0개로 끝낸다")
    void wrong_extraOnly() {
        Item c = f.item("C", 50);
        receive(10, 5);
        Long id = reportWrong(List.of(), wrong(c, 1));
        confirmWrong(id, List.of(), wrong(c, 1));
        receiveReturn(id, c, 0);
        assertThat(f.hqStockOf(c)).isEqualTo(49);
        assertThat(status(id)).isEqualTo(ChangeRequestStatus.DONE);
    }

    @Test
    @DisplayName("오배송: 잘못 온 상품은 필수이고, 본사 재고 기록이 모자라면 아무것도 바뀌지 않는다")
    void wrong_validation() {
        Item c = f.item("C", 1);
        receive(8, 5);
        assertCode(() -> reportWrong(List.of(qty(0, 2))), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertCode(() -> reportWrong(List.of(), wrong(c, 0)), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertCode(() -> reportWrong(List.of(), wrong(c, 1), wrong(c, 1)), ErrorCode.INVALID_ISSUE_QUANTITY);
        Long id = reportWrong(List.of(qty(0, 2)), wrong(c, 2));

        assertCode(() -> confirmWrong(id, List.of(ok(0, 2, IssueStoreStock.NOT_COUNTED, true))), ErrorCode.INVALID_ISSUE_QUANTITY);   // 신고된 상품이 빠짐
        assertCode(() -> confirmWrong(id, List.of(ok(0, 0, null, false)), wrong(c, 0)), ErrorCode.INVALID_ISSUE_QUANTITY);
        assertThatThrownBy(() -> confirmWrong(id, List.of(ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), wrong(c, 2)))
                .hasMessageContaining("본사 재고를 먼저 맞춰 주세요").extracting("code").isEqualTo(ErrorCode.STOCK_SHORTAGE);
        assertStock(a, 100, 8);
        assertThat(f.hqStockOf(c)).isEqualTo(1);
        assertThat(detail(id).confirmed()).isFalse();

        Long shortage = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        assertCode(() -> confirmWrong(shortage, List.of(ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), wrong(c, 1)), ErrorCode.INVALID_ISSUE_QUANTITY);
    }

    @Test
    @DisplayName("매장 목록의 단계: 접수 → (매장 수령 확인) → (본사 수량 확인) → 처리 완료로 한 칸씩 옮겨 가고, 같은 매장 직원이 함께 본다")
    void storeList_movesThroughSteps() {
        User coworker = f.user(store, "issue-coworker");
        User stranger = f.user(f.store("다른매장"), "issue-stranger");
        // 수령 확인이 빠진 예전 신고와, 재고로 처리하지 않는 '기타' 신고
        Long id = f.tx.execute(t -> requestRepository.save(ChangeRequest.builder().store(store).requester(employee)
                .category(ChangeRequestCategory.DELIVERY_ISSUE).issueType(DeliveryIssueType.SHORTAGE)
                .refType(ChangeRequestRefType.ORDER).refId(order.getId()).refLabel("발주").title("예전 신고").content("내용").build()).getId());
        requestIds.add(id);
        Long other = report(DeliveryIssueType.OTHER);

        assertSteps(coworker, List.of(other, id), List.of(), List.of(), List.of());
        receive(8, 5);
        assertSteps(coworker, List.of(other), List.of(id), List.of(), List.of());
        confirm(id, ok(0, 2, IssueStoreStock.NOT_COUNTED, true));
        assertSteps(coworker, List.of(other), List.of(), List.of(id), List.of());
        refund(id, qty(0, 2));
        assertSteps(coworker, List.of(other), List.of(), List.of(), List.of(id));
        assertSteps(stranger, List.of(), List.of(), List.of(), List.of());
    }

    @Test
    @DisplayName("매장 목록의 단계: 잘못 온 상품만 확인한 오배송도 '본사 수량 확인'에 있다")
    void storeList_wrongOnly() {
        Item c = f.item("C", 50);
        receive(10, 5);
        Long id = reportWrong(List.of(), wrong(c, 2));
        assertSteps(employee, List.of(), List.of(id), List.of(), List.of());
        confirmWrong(id, List.of(), wrong(c, 2));
        assertSteps(employee, List.of(), List.of(), List.of(id), List.of());
    }

    /** 단계마다 그 요청들만 있고, 탭의 건수도 같다 */
    private void assertSteps(User viewer, List<Long> requested, List<Long> received, List<Long> counted, List<Long> finished) {
        Map<RequestStep, List<Long>> expected = Map.of(RequestStep.REQUESTED, requested, RequestStep.RECEIVED, received,
                RequestStep.COUNTED, counted, RequestStep.FINISHED, finished);
        expected.forEach((step, ids) -> {
            assertThat(requestService.getStoreRequests(viewer.getId(), ActorRole.EMPLOYEE, StoreRequestView.TO_HQ, step, false, 0).getContent())
                    .as(step.name()).extracting(Response::getRequestId).containsExactlyElementsOf(ids);
            assertThat(requestService.getStoreRequestCounts(viewer.getId(), ActorRole.EMPLOYEE, StoreRequestView.TO_HQ, false).get(step)).isEqualTo(ids.size());
        });
    }

    @Test
    @DisplayName("오배송: 매장은 본사 확인 뒤 자기 매장 신고만 보냈다고 알리고, 돌려받기는 본사만 한다")
    void wrong_whoCanDoWhat() {
        Item c = f.item("C", 50);
        receive(8, 5);
        Long id = reportWrong(List.of(qty(0, 2)), wrong(c, 2));
        confirmWrong(id, List.of(ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), wrong(c, 2));
        User owner = f.user(store, "issue-owner");
        User stranger = f.user(f.store("다른매장"), "issue-stranger");
        User coworker = f.user(store, "issue-coworker");

        assertThat(requestService.getDetail(owner.getId(), ActorRole.OWNER, id).wrong().canSend()).isTrue();
        assertThat(requestService.getDetail(owner.getId(), ActorRole.OWNER, id).wrong().items().get(0).hqStock()).isNull();
        assertThat(requestService.getDetail(coworker.getId(), ActorRole.EMPLOYEE, id).wrong().canSend()).as("보기만 한다").isFalse();
        assertThat(detail(id).wrong().canSend()).isFalse();
        assertCode(() -> requestService.sendReturn(stranger.getId(), ActorRole.OWNER, id, null), ErrorCode.FORBIDDEN);
        assertCode(() -> requestService.sendReturn(coworker.getId(), ActorRole.EMPLOYEE, id, null), ErrorCode.FORBIDDEN);
        assertCode(() -> requestService.sendReturn(admin.getId(), ActorRole.ADMIN, id, null), ErrorCode.FORBIDDEN);
        assertCode(() -> issueService.receiveReturn(owner.getId(), ActorRole.OWNER, id, List.of(new ReturnLine(c.getItemId(), 2))), ErrorCode.FORBIDDEN);
        requestService.sendReturn(owner.getId(), ActorRole.OWNER, id, null);
        assertThat(detail(id).wrong().sentAt()).isNotNull();
    }

    @Test
    @DisplayName("다른 처리가 같은 상품의 본사 재고를 바꾸는 중이면 기다렸다가, 바뀐 수량에 이어서 반영한다 (충돌 오류로 거절하지 않는다)")
    void waitsForOtherStockChange() {
        Item c = f.item("C", 50);
        receive(8, 5);
        Long id = reportWrong(List.of(qty(0, 2)), wrong(c, 2));

        whileAddingStock(a, 7, () -> confirmWrong(id, List.of(ok(0, 2, IssueStoreStock.NOT_COUNTED, true)), wrong(c, 2)));
        assertStock(a, 109, 8);

        whileAddingStock(a, 7, () -> issueService.resend(admin.getId(), ActorRole.ADMIN, id, List.of(qty(0, 2))));
        assertStock(a, 114, 8);

        whileAddingStock(c, 7, () -> receiveReturn(id, c, 2));
        assertThat(f.hqStockOf(c)).isEqualTo(57);
    }

    @Test
    @DisplayName("다른 발주의 신고를 누가 처리하는 중이어도 기다리지 않고 환불한다 (MySQL에서 남의 신고까지 잠그려다 교착 상태가 되던 문제)")
    void refundDoesNotWaitForOtherOrdersReport() {
        receive(8, 5);
        Long mine = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        confirm(mine, ok(0, 2, IssueStoreStock.NOT_COUNTED, true));

        OrderRequest first = order;
        order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(a, b), List.of(10, 5));
        receive(8, 5);
        Long others = report(DeliveryIssueType.SHORTAGE, qty(0, 2));
        order = first;

        f.tx.executeWithoutResult(t -> {
            requestRepository.findByIdWithLock(others).orElseThrow();
            CompletableFuture<Void> refund = CompletableFuture.runAsync(() -> refund(mine, qty(0, 2)));
            assertThatCode(() -> refund.get(10, TimeUnit.SECONDS)).as("다른 발주의 신고를 기다리지 않는다").doesNotThrowAnyException();
        });

        assertThat(status(mine)).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(status(others)).isEqualTo(ChangeRequestStatus.REQUESTED);
    }

    /** 다른 관리자가 상품을 잠그고 재고를 늘리는 사이에 action을 시작하고, 늘린 것이 저장된 뒤 action이 끝나기를 기다린다 */
    private void whileAddingStock(Item item, int quantity, Runnable action) {
        CompletableFuture<Void> waiting = f.tx.execute(t -> {
            itemRepository.findByIdWithLock(item.getItemId()).orElseThrow().addStock(quantity);
            CompletableFuture<Void> started = CompletableFuture.runAsync(action);
            assertThatThrownBy(() -> started.get(700, TimeUnit.MILLISECONDS)).as("잠금을 기다린다").isInstanceOf(TimeoutException.class);
            return started;
        });
        waiting.join();
    }

    // ──────────────────────────────────────────────────────────────────

    private Long reportWrong(List<ItemQuantity> missing, WrongItemQuantity... wrong) {
        Long id = requestService.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(ChangeRequestCategory.DELIVERY_ISSUE).issueType(DeliveryIssueType.WRONG_ITEM)
                .refType(ChangeRequestRefType.ORDER).refId(order.getId())
                .title("신고").content("내용").items(missing).wrongItems(List.of(wrong)).build(), null);
        requestIds.add(id);
        return id;
    }

    private void confirmWrong(Long id, List<ConfirmLine> lines, WrongItemQuantity... wrong) {
        issueService.confirm(admin.getId(), ActorRole.ADMIN, id, lines, List.of(wrong));
    }

    private WrongItemQuantity wrong(Item item, int quantity) {
        wrongItems.add(item);
        return new WrongItemQuantity(item.getItemId(), quantity);
    }

    private void sendReturn(Long id) {
        requestService.sendReturn(employee.getId(), ActorRole.EMPLOYEE, id, "CJ 123");
    }

    private void receiveReturn(Long id, Item item, int restock) {
        issueService.receiveReturn(admin.getId(), ActorRole.ADMIN, id, List.of(new ReturnLine(item.getItemId(), restock)));
    }

    private void done(Long id) {
        requestService.changeStatus(admin.getId(), ActorRole.ADMIN, id, new StatusRequest(ChangeRequestStatus.DONE, "처리함"));
    }

    private Long report(DeliveryIssueType type, ItemQuantity... items) {
        Long id = requestService.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(ChangeRequestCategory.DELIVERY_ISSUE).issueType(type)
                .refType(ChangeRequestRefType.ORDER).refId(order.getId())
                .title("신고").content("내용").items(List.of(items)).build(), null);
        requestIds.add(id);
        return id;
    }

    private void confirm(Long id, ConfirmLine... lines) {
        issueService.confirm(admin.getId(), ActorRole.ADMIN, id, List.of(lines), List.of());
    }

    private void refund(Long id, ItemQuantity... items) {
        issueService.refund(admin.getId(), ActorRole.ADMIN, id, List.of(items));
    }

    private ItemQuantity qty(int index, int quantity) {
        return new ItemQuantity(detailId(index), quantity);
    }

    private ConfirmLine ok(int index, int quantity, IssueStoreStock storeStock, boolean backToHq) {
        return new ConfirmLine(detailId(index), quantity, storeStock, backToHq);
    }

    private Long detailId(int index) {
        return f.detailsOf(order).get(index).getOrderDetailId();
    }

    /** 처음 수령 확인: A, B의 받은 수량 */
    private void receive(int qtyA, int qtyB) {
        List<OrderDetail> d = f.detailsOf(order);
        receiptService.receive(employee.getId(), order.getId(), new ReceiveRequest(List.of(
                new ReceiveLine(d.get(0).getOrderDetailId(), qtyA), new ReceiveLine(d.get(1).getOrderDetailId(), qtyB))));
    }

    private void receiveResend(int index, int quantity) {
        receiptService.receive(employee.getId(), order.getId(), new ReceiveRequest(List.of(new ReceiveLine(detailId(index), quantity))));
    }

    private Detail detail(Long id) {
        return requestService.getDetail(admin.getId(), ActorRole.ADMIN, id);
    }

    private IssueLine line(Long id, int index) {
        return detail(id).order().getLines().get(index);
    }

    private ChangeRequestStatus status(Long id) {
        return detail(id).request().getStatus();
    }

    private long balance() {
        return accountRepository.findByStoreId(store.getId()).orElseThrow().getBalance();
    }

    private void assertStock(Item item, int hq, int inStore) {
        assertThat(f.hqStockOf(item)).as("본사 재고").isEqualTo(hq);
        assertThat(f.qtyOf(storeStockRepository.findByStore_IdAndItem_ItemId(store.getId(), item.getItemId()).orElseThrow()))
                .as("매장 재고").isEqualTo(inStore);
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).extracting("code").isEqualTo(code);
    }
}
