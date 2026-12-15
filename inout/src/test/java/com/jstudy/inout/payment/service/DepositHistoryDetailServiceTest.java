package com.jstudy.inout.payment.service;

import com.jstudy.inout.payment.entity.DepositSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.notification.repository.NotificationRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.dto.CardChargeDto;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Related;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Response;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Row;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Section;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Source;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Step;
import com.jstudy.inout.payment.entity.ChargeStatus;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.DepositSourceType;
import org.springframework.test.util.ReflectionTestUtils;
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
import java.util.Comparator;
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
 * 예치금 거래 상세: 실제 충전·결제·환불 흐름이 남긴 기록을 읽어, 그 돈이 생긴 원래 건을 찾는지 본다.
 * 원래 건은 거래 내역의 원래 건 칸으로 찾는다. 설명 문구를 바꿔도 상세가 그대로인지도 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class DepositHistoryDetailServiceTest {

    @MockBean private MailComponent mailComponent;
    @MockBean private PaymentGateway gateway;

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
    private Store otherStore;
    private User owner;
    private User employee;
    private User admin;
    private final List<Long> requestIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, stockHistoryRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        store = f.store("거래상세매장");
        otherStore = f.store("거래상세다른매장");
        owner = f.user(store, "hd-owner");
        employee = f.user(store, "hd-emp");
        admin = f.user(null, "hd-admin");
        when(gateway.clientKey()).thenReturn("test_gck_dummy");
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenAnswer(inv -> new PaymentApproval(inv.getArgument(2), "카드", "4330********123*", LocalDateTime.now(), null));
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
    @DisplayName("충전 신청 승인: 직원 요청 → 점주 신청 → 본사 조정 승인 → 충전 순서와 금액·사유를 보여 준다")
    void chargeRequest_showsWholeFlow() {
        Long staffRequest = staffDepositRequest();
        chargeService.requestCharge(owner.getId(), 500_000L, "다음 주 원두 발주", staffRequest);
        Long chargeId = chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(owner.getId()).stream()
                .filter(c -> c.getStatus() == ChargeStatus.PENDING).findFirst().orElseThrow().getId();
        chargeService.approveCharge(admin.getId(), chargeId, 300_000L, "이번 달 한도");

        DepositHistory h = only(TransactionType.CHARGE);
        assertThat(h.getSourceType()).isEqualTo(DepositSourceType.CHARGE_REQUEST);
        assertThat(h.getSourceId()).isEqualTo(chargeId);
        Response d = detailService.forAdmin(h.getId());

        assertThat(d.getSource()).isEqualTo(Source.CHARGE_REQUEST);
        assertThat(d.getSummary()).contains("조정");
        assertThat(d.getAmount()).isEqualTo(300_000L);
        assertThat(d.getBalanceBefore()).isZero();
        assertThat(d.getBalanceAfter()).isEqualTo(300_000L);
        assertThat(d.getSteps()).extracting(Step::getLabel)
                .containsExactly("직원이 충전을 요청함", "점주가 본사에 충전 신청", "본사가 금액을 조정해 승인", "매장 예치금에 충전");
        assertThat(d.getSteps().get(3).isCurrent()).isTrue();
        Section charge = section(d, "충전 신청");
        assertThat(value(charge, "신청 금액")).isEqualTo("500,000원");
        assertThat(value(charge, "승인 금액")).isEqualTo("300,000원");
        assertThat(value(charge, "조정 사유")).isEqualTo("이번 달 한도");
        assertThat(value(charge, "신청 사유")).isEqualTo("다음 주 원두 발주");
        assertThat(row(charge, "신청 번호").getLink()).isEqualTo("/admin/deposit/charges/" + chargeId);
        assertThat(row(section(d, "직원 충전 요청"), "요청 번호").getLink()).as("직원 충전 요청은 본사가 다루지 않는다").isNull();

        Response mine = detailService.forStore(d.getId(), store.getId());
        assertThat(row(section(mine, "충전 신청"), "신청 번호").getLink()).as("점주에게는 본사 화면 주소를 주지 않는다").isNull();
        assertThat(row(section(mine, "직원 충전 요청"), "요청 번호").getLink())
                .as("예치금 충전 요청은 수정 요청 목록이 아니라 [예치금 → 충전 요청]에 있다").isEqualTo("/owner/deposit/requests");

        Response staff = detailService.forEmployee(d.getId(), employee.getId());
        assertThat(row(section(staff, "직원 충전 요청"), "요청 번호").getLink()).isEqualTo("/emp/deposit/requests");
        assertThat(row(section(staff, "충전 신청"), "신청 번호").getLink()).isNull();
    }

    @Test
    @DisplayName("다른 매장의 거래는 점주가 번호를 알아도 볼 수 없다")
    void otherStore_notFound() {
        depositService.chargeDeposit(owner.getId(), admin.getId(), null, DepositDto.ChargeRequest.builder().amount(10L).description("지급").build(), DepositSource.manual());
        Long id = only(TransactionType.CHARGE).getId();

        assertThatThrownBy(() -> detailService.forStore(id, otherStore.getId()))
                .extracting("code").isEqualTo(ErrorCode.DEPOSIT_HISTORY_NOT_FOUND);
        User otherEmployee = f.user(otherStore, "hd-other-emp");
        assertThatThrownBy(() -> detailService.forEmployee(id, otherEmployee.getId()))
                .as("다른 매장 직원도 볼 수 없다")
                .extracting("code").isEqualTo(ErrorCode.DEPOSIT_HISTORY_NOT_FOUND);
        assertThat(detailService.forEmployee(id, employee.getId()).getSource()).isEqualTo(Source.MANUAL);
        assertThat(detailService.forStore(id, store.getId()).getSource()).isEqualTo(Source.MANUAL);
    }

    @Test
    @DisplayName("카드 충전: 결제 수단·가린 카드 번호·주문번호와 결제 승인 → 충전 순서를 보여 준다")
    void cardCharge_showsPayment() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), 50_000L, null);
        cardChargeService.confirm(owner.getId(), "pay_detail_key", p.getOrderId(), 50_000L);

        DepositHistory h = only(TransactionType.CHARGE);
        assertThat(h.getSourceType()).isEqualTo(DepositSourceType.CARD_CHARGE);
        assertThat(h.getSourceId()).isEqualTo(cardChargeRepository.findByOrderId(p.getOrderId()).orElseThrow().getId());
        Response d = detailService.forStore(h.getId(), store.getId());

        assertThat(d.getSource()).isEqualTo(Source.CARD_CHARGE);
        Section card = section(d, "카드 결제");
        assertThat(value(card, "주문번호")).isEqualTo(p.getOrderId());
        assertThat(value(card, "결제 수단")).isEqualTo("카드");
        assertThat(value(card, "카드 번호")).isEqualTo("4330********123*");
        assertThat(value(card, "더 취소할 수 있는 금액")).isEqualTo("50,000원");
        assertThat(d.getSteps()).extracting(Step::getLabel).containsExactly("결제창에서 결제 시작", "카드 결제 승인", "매장 예치금에 충전");

        Section staffView = section(detailService.forEmployee(d.getId(), employee.getId()), "카드 결제");
        assertThat(staffView.getRows()).extracting(Row::getLabel).as("점주 카드의 번호·영수증은 직원에게 보이지 않는다")
                .contains("결제 수단", "결제 금액").doesNotContain("카드 번호", "영수증");
    }

    @Test
    @DisplayName("발주 환불: 같은 발주의 결제·환불만 모으고, 번호가 앞자리만 같은 다른 발주는 섞지 않는다")
    void orderRefund_collectsSameOrderOnly() {
        Item cup = f.item("상세컵", 100);
        Item lid = f.item("상세뚜껑", 100);
        OrderRequest order = f.receivedOrder(employee, List.of(cup, lid), List.of(3, 2));
        depositService.chargeDeposit(owner.getId(), admin.getId(), null,
                DepositDto.ChargeRequest.builder().amount(100_000L).description("지급").build(), DepositSource.manual());
        depositService.deductDeposit(employee.getId(), owner.getId(), 5_000L, "점주 승인 결제 — 발주 #" + order.getId(),
                DepositSource.orderPayment(order.getId()));
        Long lidLine = f.detailsOf(order).get(1).getOrderDetailId();
        depositService.refundDeposit(employee.getId(), admin.getId(), DepositDto.RefundRequest.builder()
                .amount(2_000L).description("품목 반려 부분 환불 (#" + order.getId() + " - " + lid.getName() + ")").build(),
                DepositSource.orderItem(order.getId(), lidLine));
        // 번호가 앞자리만 같은 다른 발주의 결제
        depositService.deductDeposit(employee.getId(), owner.getId(), 1_000L, "발주 결제 (#" + order.getId() + "9)",
                DepositSource.orderPayment(order.getId() * 10 + 9));

        DepositHistory refund = only(TransactionType.REFUND);
        assertOrderRefundDetail(refund, order, lid);

        // 설명 문구를 모두 바꿔도 상세는 그대로다 (원래 건 칸으로 찾는다)
        f.tx.executeWithoutResult(t -> historyRepository.findAllById(List.of(refund.getId())).forEach(x ->
                ReflectionTestUtils.setField(x, "description", "문구를 바꾼 환불")));
        f.tx.executeWithoutResult(t -> historyRepository.findAll().stream()
                .filter(x -> order.getId().equals(x.getRelatedOrderId()) && x.getType() == TransactionType.PAYMENT)
                .forEach(x -> ReflectionTestUtils.setField(x, "description", "문구를 바꾼 결제")));
        assertOrderRefundDetail(refund, order, lid);
    }

    private void assertOrderRefundDetail(DepositHistory refund, OrderRequest order, Item lid) {
        Response d = detailService.forStore(refund.getId(), store.getId());

        assertThat(d.getSource()).isEqualTo(Source.ORDER);
        assertThat(d.getSummary()).contains("일부를 반려");
        assertThat(d.getOrder().getId()).isEqualTo(order.getId());
        assertThat(d.getOrder().getLink()).isEqualTo("/owner/orders/" + order.getId());
        assertThat(d.getOrder().getLines()).filteredOn(l -> l.isFocus()).extracting(l -> l.getItemName())
                .as("반려된 품목을 짚는다").containsExactly(lid.getName());
        assertThat(d.getRelated()).extracting(Related::getType).containsExactly("PAYMENT", "REFUND");
        assertThat(d.getRelated()).filteredOn(Related::isCurrent).extracting(Related::getId).containsExactly(refund.getId());
        assertThat(d.getSteps().get(0).getLabel()).isEqualTo("직원이 발주 기안");
        assertThat(detailService.forAdmin(refund.getId()).getOrder().getLink()).isEqualTo("/admin/orders/" + order.getId());
        assertThat(detailService.forEmployee(refund.getId(), employee.getId()).getOrder().getLink()).isEqualTo("/emp/orders/" + order.getId());
    }

    @Test
    @DisplayName("새 환불은 원래 건(종류·번호)과 발주 번호를 함께 남긴다")
    void refund_keepsSourceAndOrderId() {
        depositService.chargeDeposit(owner.getId(), admin.getId(), null, DepositDto.ChargeRequest.builder().amount(10L).description("지급").build(), DepositSource.manual());
        depositService.refundDeposit(employee.getId(), admin.getId(),
                DepositDto.RefundRequest.builder().amount(10L).description("환불").build(), DepositSource.orderReject(77L));

        DepositHistory refund = only(TransactionType.REFUND);
        assertThat(refund.getSourceType()).isEqualTo(DepositSourceType.ORDER_REJECT);
        assertThat(refund.getSourceId()).isEqualTo(77L);
        assertThat(refund.getRelatedOrderId()).isEqualTo(77L);
        assertThat(only(TransactionType.CHARGE).getSourceType()).isEqualTo(DepositSourceType.MANUAL);
    }

    @Test
    @DisplayName("원래 건을 모르면 '직접 지급'이라고 추측하지 않고 모른다고 안내한다")
    void unknownSource_doesNotGuessManual() {
        // 원래 건이 지워진 충전 (번호는 있지만 그 신청이 없다)
        depositService.chargeDeposit(owner.getId(), admin.getId(), null,
                DepositDto.ChargeRequest.builder().amount(10L).description("예치금 충전 요청 승인 (요청번호: 1)").build(),
                DepositSource.chargeRequest(987_654_321L));
        Response d = detailService.forStore(only(TransactionType.CHARGE).getId(), store.getId());

        assertThat(d.getSource()).isEqualTo(Source.UNKNOWN);
        assertThat(d.getSummary()).contains("원래 건 정보가 남아 있지 않은").doesNotContain("직접");
        assertThat(d.getSections()).isEmpty();
        assertThat(d.getDescription()).as("설명은 그대로 보여 준다").isEqualTo("예치금 충전 요청 승인 (요청번호: 1)");

        // 칸이 비어 있는 기록(채우기 전)도 같다
        f.tx.executeWithoutResult(t -> historyRepository.findAllById(List.of(d.getId())).forEach(x -> {
            ReflectionTestUtils.setField(x, "sourceType", null);
            ReflectionTestUtils.setField(x, "sourceId", null);
        }));
        assertThat(detailService.forAdmin(d.getId()).getSource()).isEqualTo(Source.UNKNOWN);
    }

    private Long staffDepositRequest() {
        Long id = changeRequestService.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(ChangeRequestCategory.DEPOSIT_CHARGE).amount(500_000L)
                .title("예치금 충전 요청").content("다음 주 발주").build(), null);
        requestIds.add(id);
        return id;
    }

    private DepositHistory only(TransactionType type) {
        List<DepositHistory> list = historyRepository.findByDepositAccountIdOrderByCreatedAtDesc(
                        accountRepository.findByStoreId(store.getId()).orElseThrow().getId(), Pageable.unpaged()).getContent()
                .stream().filter(h -> h.getType() == type).sorted(Comparator.comparing(DepositHistory::getId)).toList();
        assertThat(list).hasSize(1);
        return list.get(0);
    }

    private static Section section(Response d, String title) {
        return d.getSections().stream().filter(s -> s.getTitle().equals(title)).findFirst().orElseThrow();
    }

    private static Row row(Section s, String label) {
        return s.getRows().stream().filter(r -> r.getLabel().equals(label)).findFirst().orElseThrow();
    }

    private static String value(Section s, String label) {
        return row(s, label).getValue();
    }
}
