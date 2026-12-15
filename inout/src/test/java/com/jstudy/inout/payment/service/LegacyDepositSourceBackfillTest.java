package com.jstudy.inout.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.notification.repository.NotificationRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.dto.CardChargeDto;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Response;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Source;
import com.jstudy.inout.payment.entity.ChargeStatus;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.DepositSource;
import com.jstudy.inout.payment.entity.DepositSourceType;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.gateway.PaymentApproval;
import com.jstudy.inout.payment.gateway.PaymentGateway;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.payment.repository.ChargeRequestRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
 * 원래 건 칸이 생기기 전 기록 채우기: 그때 서버·데모 데이터가 남긴 설명 형식을 그대로 넣어 두고, 채운 뒤 원래 건을 맞게 찾는지 본다.
 * 여기의 설명 글은 예전 형식을 고정해 둔 것이다. 지금 서버의 문구가 바뀌어도 이 테스트는 고치지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
class LegacyDepositSourceBackfillTest {

    @MockBean private MailComponent mailComponent;
    @MockBean private PaymentGateway gateway;

    @Autowired private LegacyDepositSourceBackfill backfill;
    @Autowired private DepositHistoryDetailService detailService;
    @Autowired private DepositService depositService;
    @Autowired private ChargeService chargeService;
    @Autowired private CardChargeService cardChargeService;
    @Autowired private ChangeRequestService changeRequestService;
    @Autowired private ChargeRequestRepository chargeRepository;
    @Autowired private CardChargeRepository cardChargeRepository;
    @Autowired private ChangeRequestRepository requestRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private DepositAccountRepository accountRepository;
    @Autowired private DepositHistoryRepository historyRepository;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private StoreStockRepository storeStockRepository;
    @Autowired private StoreStockHistoryRepository stockHistoryRepository;
    @Autowired private StockCountSheetRepository sheetRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private DeliveryRepository deliveryRepository;

    private StoreStockFixture f;
    private Store store;
    private User owner;
    private User employee;
    private User admin;
    private final List<Long> requestIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, stockHistoryRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        store = f.store("원래건채우기매장");
        owner = f.user(store, "ls-owner");
        employee = f.user(store, "ls-emp");
        admin = f.user(null, "ls-admin");
        when(gateway.clientKey()).thenReturn("test_gck_dummy");
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenAnswer(inv -> new PaymentApproval(inv.getArgument(2), "카드", "4330********123*", LocalDateTime.now(), null));
        // 계좌를 만든다
        depositService.chargeDeposit(owner.getId(), admin.getId(), null,
                DepositDto.ChargeRequest.builder().amount(1_000_000L).description("준비").build(), DepositSource.manual());
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> {
            cardChargeRepository.deleteAll(cardChargeRepository.findAll().stream()
                    .filter(c -> c.getUser().getId().equals(owner.getId())).toList());
            chargeRepository.deleteAll(chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(owner.getId()));
            accountRepository.findByStoreId(store.getId()).ifPresent(a -> {
                historyRepository.deleteAll(historyRepository
                        .findByDepositAccountIdOrderByCreatedAtDesc(a.getId(), Pageable.unpaged()).getContent());
                accountRepository.delete(a);
            });
            requestRepository.deleteAllById(requestIds);
            for (User u : List.of(owner, employee, admin)) {
                notificationRepository.deleteAll(notificationRepository.findAllByRecipientId(u.getId()));
            }
        });
        f.cleanUp();
    }

    @Test
    @DisplayName("충전: 충전 신청(실제·데모 형식)·카드 결제는 그 건으로, 번호 없는 충전은 직접 지급으로, 사라진 신청은 모름으로 채운다")
    void charges() {
        Long chargeId = approvedChargeRequest();
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), 50_000L, null);
        cardChargeService.confirm(owner.getId(), "pay_legacy_key", p.getOrderId(), 50_000L);
        Long cardId = cardChargeRepository.findByOrderId(p.getOrderId()).orElseThrow().getId();

        Long real = legacy(TransactionType.CHARGE, "예치금 충전 요청 승인 (요청번호: " + chargeId + ") — 신청 300,000원 → 승인 200,000원", null);
        Long demo = legacy(TransactionType.CHARGE, "예치금 충전 승인 (요청 #" + chargeId + ")", null);
        Long card = legacy(TransactionType.CHARGE, "카드 충전 (주문번호 " + p.getOrderId() + ")", null);
        Long manual = legacy(TransactionType.CHARGE, "가맹 계약 초기 예치금", null);
        Long gone = legacy(TransactionType.CHARGE, "예치금 충전 요청 승인 (요청번호: 987654321)", null);

        Map<DepositSourceType, Integer> filled = backfill.fillBatch(500);

        assertSource(real, DepositSourceType.CHARGE_REQUEST, chargeId);
        assertSource(demo, DepositSourceType.CHARGE_REQUEST, chargeId);
        assertSource(card, DepositSourceType.CARD_CHARGE, cardId);
        assertSource(manual, DepositSourceType.MANUAL, null);
        assertSource(gone, DepositSourceType.UNKNOWN, null);
        assertThat(filled).containsEntry(DepositSourceType.UNKNOWN, 1);
        assertThat(detailService.forAdmin(demo).getSource()).isEqualTo(Source.CHARGE_REQUEST);
        assertThat(detailService.forAdmin(gone).getSource()).as("사라진 신청을 직접 지급이라고 하지 않는다").isEqualTo(Source.UNKNOWN);
        assertThat(backfill.fillBatch(500)).as("두 번째부터는 할 일이 없다").isEmpty();
    }

    @Test
    @DisplayName("발주 결제·환불: 예전 설명으로 발주와 이유(결제·수량 변경·취소·반려·재고 부족·품목 반려·배송 신고)를 찾고 발주 번호도 채운다")
    void orderMoney() {
        Item cup = f.item("채우기컵", 100);
        Item lid = f.item("채우기뚜껑", 100);
        OrderRequest order = f.receivedOrder(employee, List.of(cup, lid), List.of(3, 2));
        Long o = order.getId();
        Long lidLine = f.detailsOf(order).get(1).getOrderDetailId();
        Long issueId = changeRequest();

        Long pay = legacy(TransactionType.PAYMENT, "점주 승인 결제 — 발주 #" + o, o);
        Long demoPay = legacy(TransactionType.PAYMENT, "발주 결제 (#" + o + ")", o);
        Long morePay = legacy(TransactionType.PAYMENT, "발주 수량 변경 추가 결제 — 발주 #" + o, o);
        // 예전 환불은 발주 번호 칸이 비어 있었다
        Long partial = legacy(TransactionType.REFUND, "품목 반려 부분 환불 (#" + o + " - " + lid.getName() + ")", null);
        Long reject = legacy(TransactionType.REFUND, "관리자 전체 반려로 인한 예치금 환불 (주문번호: #" + o + ")", null);
        Long demoReject = legacy(TransactionType.REFUND, "본사 반려 환불 (#" + o + ")", o);
        Long change = legacy(TransactionType.REFUND, "발주 수량 변경 환불 — 발주 #" + o, null);
        Long cancel = legacy(TransactionType.REFUND, "발주 취소 환불 — 발주 #" + o, null);
        Long shortNew = legacy(TransactionType.REFUND, "재고 부족으로 인한 시스템 자동 취소 및 환불 (발주 #" + o + ")", null);
        Long shortOld = legacy(TransactionType.REFUND, "재고 부족으로 인한 시스템 자동 취소 및 환불", null);
        Long issue = legacy(TransactionType.REFUND, "수량 부족 환불 (발주 #" + o + ", 신고 #" + issueId + ")", null);
        Long manualRefund = legacy(TransactionType.REFUND, "본사 정산 환불", null);
        Long goneOrder = legacy(TransactionType.REFUND, "발주 취소 환불 — 발주 #987654321", null);

        backfill.fillBatch(500);

        assertSource(pay, DepositSourceType.ORDER_PAYMENT, o);
        assertSource(demoPay, DepositSourceType.ORDER_PAYMENT, o);
        assertSource(morePay, DepositSourceType.ORDER_CHANGE, o);
        assertSource(partial, DepositSourceType.ORDER_ITEM, lidLine);
        assertSource(reject, DepositSourceType.ORDER_REJECT, o);
        assertSource(demoReject, DepositSourceType.ORDER_REJECT, o);
        assertSource(change, DepositSourceType.ORDER_CHANGE, o);
        assertSource(cancel, DepositSourceType.ORDER_CANCEL, o);
        assertSource(shortNew, DepositSourceType.ORDER_STOCK_SHORT, o);
        assertSource(shortOld, DepositSourceType.UNKNOWN, null);
        assertSource(issue, DepositSourceType.DELIVERY_ISSUE, issueId);
        assertSource(manualRefund, DepositSourceType.MANUAL, null);
        assertSource(goneOrder, DepositSourceType.UNKNOWN, null);
        for (Long id : List.of(partial, reject, change, cancel, shortNew, issue)) {
            assertThat(historyRepository.findById(id).orElseThrow().getRelatedOrderId()).as("비어 있던 발주 번호를 채운다").isEqualTo(o);
        }

        Response d = detailService.forStore(partial, store.getId());
        assertThat(d.getSummary()).contains("일부를 반려");
        assertThat(d.getOrder().getLines()).filteredOn(l -> l.isFocus()).extracting(l -> l.getItemName()).containsExactly(lid.getName());
        assertThat(d.getRelated()).as("같은 발주의 예전 거래를 모두 모은다 (발주 번호가 없는 예전 재고 부족 환불은 빼고)").hasSize(10);
        assertThat(detailService.forStore(shortOld, store.getId()).getSource())
                .as("어느 발주인지 모르는 재고 부족 환불을 직접 환불이라고 하지 않는다").isEqualTo(Source.UNKNOWN);
    }

    @Test
    @DisplayName("카드 충전 취소: 취소 요청과 이어지지 않은 예전 기록은 원래 카드 결제로 채운다")
    void cardCancelWithoutRequest() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), 50_000L, null);
        cardChargeService.confirm(owner.getId(), "pay_legacy_cancel", p.getOrderId(), 50_000L);
        Long cardId = cardChargeRepository.findByOrderId(p.getOrderId()).orElseThrow().getId();
        Long deduct = legacy(TransactionType.CARD_CANCEL, "카드 충전 취소 (주문번호 " + p.getOrderId() + ")", null);
        Long lost = legacy(TransactionType.CARD_CANCEL_REVERT, "카드 충전 취소 실패로 되돌림 (주문번호 DEP-없는주문)", null);

        backfill.fillBatch(500);

        assertSource(deduct, DepositSourceType.CARD_CHARGE, cardId);
        assertSource(lost, DepositSourceType.UNKNOWN, null);
        Response d = detailService.forStore(deduct, store.getId());
        assertThat(d.getSource()).isEqualTo(Source.CARD_CANCEL);
        assertThat(d.getSections()).extracting(s -> s.getTitle()).containsExactly("원래 카드 결제");
    }

    /** 원래 건 칸이 생기기 전처럼, 칸을 비운 거래를 남긴다 */
    private Long legacy(TransactionType type, String description, Long relatedOrderId) {
        return f.tx.execute(t -> {
            DepositAccount account = accountRepository.findByStoreId(store.getId()).orElseThrow();
            return historyRepository.save(DepositHistory.builder().depositAccount(account).type(type).amount(1L)
                    .description(description).relatedOrderId(relatedOrderId).processedBy(admin.getId())
                    .balanceAfter(account.getBalance()).build()).getId();
        });
    }

    private void assertSource(Long historyId, DepositSourceType type, Long sourceId) {
        DepositHistory h = historyRepository.findById(historyId).orElseThrow();
        assertThat(h.getSourceType()).as(h.getDescription()).isEqualTo(type);
        assertThat(h.getSourceId()).as(h.getDescription()).isEqualTo(sourceId);
    }

    private Long approvedChargeRequest() {
        chargeService.requestCharge(owner.getId(), 300_000L, "행사 준비", null);
        Long id = chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(owner.getId()).stream()
                .filter(c -> c.getStatus() == ChargeStatus.PENDING).findFirst().orElseThrow().getId();
        chargeService.approveCharge(admin.getId(), id, 300_000L, null);
        return id;
    }

    private Long changeRequest() {
        Long id = changeRequestService.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(ChangeRequestCategory.DEPOSIT_CHARGE).amount(10_000L)
                .title("채우기 확인용 요청").content("내용").build(), null);
        requestIds.add(id);
        return id;
    }
}
