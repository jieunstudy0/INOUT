package com.jstudy.inout.request;

import com.jstudy.inout.payment.entity.DepositSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.config.DepositRequesterBackfillRunner;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.notification.repository.NotificationRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.dto.DepositEmpDto.HistoryItem;
import com.jstudy.inout.payment.entity.ChargeRequest;
import com.jstudy.inout.payment.entity.ChargeStatus;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.repository.ChargeRequestRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.payment.service.ChargeService;
import com.jstudy.inout.payment.service.DepositEmpService;
import com.jstudy.inout.payment.service.DepositService;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import com.jstudy.inout.payment.entity.CardChargeStatus;
import com.jstudy.inout.payment.gateway.PaymentApproval;
import com.jstudy.inout.payment.gateway.PaymentGateway;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.payment.service.CardChargeService;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 예치금 충전 흐름: 직원 요청 → 점주가 사유와 함께 본사에 신청(직원 요청 '처리 중') → 본사 승인('완료')·반려('반려'+사유).
 * 본사가 처리한 결과가 직원 요청 상태에도 그대로 보여야 한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class DepositChargeFlowTest {

    @MockBean private MailComponent mailComponent;
    @MockBean private PaymentGateway gateway;
    @Autowired private CardChargeService cardChargeService;
    @Autowired private CardChargeRepository cardChargeRepository;

    @Autowired private ChargeService chargeService;
    @Autowired private ChargeRequestRepository chargeRepository;
    @Autowired private ChangeRequestService changeRequestService;
    @Autowired private ChangeRequestRepository requestRepository;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private DepositAccountRepository accountRepository;
    @Autowired private DepositHistoryRepository depositHistoryRepository;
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

    @Autowired private DepositService depositService;
    @Autowired private DepositEmpService depositEmpService;
    @Autowired private DepositRequesterBackfillRunner backfillRunner;
    @Autowired private UserRoleRepository userRoleRepository;
    @Autowired private RoleRepository roleRepository;

    private StoreStockFixture f;
    private Store store;
    private Store otherStore;
    private User owner;
    private User employee;
    private User otherOwner;
    private User admin;
    private final List<Long> requestIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        store = f.store("충전흐름매장");
        otherStore = f.store("충전흐름다른매장");
        org.mockito.Mockito.when(gateway.clientKey()).thenReturn("test_gck_dummy");
        org.mockito.Mockito.when(gateway.confirm(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyLong()))
                .thenAnswer(inv -> new PaymentApproval(inv.getArgument(2), "카드", "4330********123*", LocalDateTime.now(), null));
        owner = f.user(store, "dc-owner");
        employee = f.user(store, "dc-emp");
        otherOwner = f.user(otherStore, "dc-other-owner");
        admin = f.user(null, "dc-admin");
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> {
            userRoleRepository.deleteByUser(owner);
            cardChargeRepository.deleteAll(cardChargeRepository.findAll().stream()
                    .filter(c -> c.getUser().getId().equals(owner.getId())).toList());
            chargeRepository.deleteAll(chargeRepository.findAll().stream()
                    .filter(c -> List.of(owner.getId(), otherOwner.getId()).contains(c.getRequestUser().getId())).toList());
            accountRepository.findByStoreId(store.getId()).ifPresent(a -> {
                depositHistoryRepository.deleteAll(depositHistoryRepository
                        .findByDepositAccountIdOrderByCreatedAtDesc(a.getId(), Pageable.unpaged()).getContent());
                accountRepository.delete(a);
            });
            requestRepository.deleteAllById(requestIds);
            for (User u : List.of(owner, employee, otherOwner, admin)) {
                notificationRepository.deleteAll(notificationRepository.findAllByRecipientId(u.getId()));
            }
        });
        f.cleanUp();
    }

    @Test
    @DisplayName("충전 신청에는 사유가 필요하다 (CHARGE_REASON_REQUIRED)")
    void request_requiresReason() {
        for (String reason : new String[] {null, "", "   "}) {
            assertThatThrownBy(() -> chargeService.requestCharge(owner.getId(), 100_000L, reason, null))
                    .extracting("code").isEqualTo(ErrorCode.CHARGE_REASON_REQUIRED);
        }
        assertThat(chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(owner.getId())).isEmpty();
    }

    @Test
    @DisplayName("직원 요청으로 신청하면 직원 요청이 '처리 중'이 되고, 본사가 승인하면 '완료'가 된다")
    void linkedRequest_inProgressThenDone() {
        Long employeeRequest = employeeDepositRequest();

        chargeService.requestCharge(owner.getId(), 500_000L, "다음 주 원두 발주", employeeRequest);
        assertThat(status(employeeRequest)).isEqualTo(ChangeRequestStatus.IN_PROGRESS);

        ChargeRequest charge = onlyCharge();
        assertThat(charge.getReason()).isEqualTo("다음 주 원두 발주");
        assertThat(charge.getChangeRequestId()).isEqualTo(employeeRequest);

        chargeService.approveCharge(admin.getId(), charge.getId());

        ChangeRequest closed = requestRepository.findById(employeeRequest).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(ChangeRequestStatus.DONE);
        assertThat(closed.getResponseMessage()).contains("500,000원", "승인");
    }

    @Test
    @DisplayName("본사가 반려하려면 사유가 필요하고, 반려하면 직원 요청도 사유와 함께 '반려'가 된다")
    void linkedRequest_rejectedWithReason() {
        Long employeeRequest = employeeDepositRequest();
        chargeService.requestCharge(owner.getId(), 300_000L, "포장재 발주", employeeRequest);
        Long chargeId = onlyCharge().getId();

        assertThatThrownBy(() -> chargeService.rejectCharge(admin.getId(), chargeId, " "))
                .extracting("code").isEqualTo(ErrorCode.REJECT_REASON_REQUIRED);
        assertThat(chargeRepository.findById(chargeId).orElseThrow().getStatus()).isEqualTo(ChargeStatus.PENDING);

        chargeService.rejectCharge(admin.getId(), chargeId, "입금 확인이 되지 않았습니다");

        assertThat(chargeRepository.findById(chargeId).orElseThrow().getRejectReason()).isEqualTo("입금 확인이 되지 않았습니다");
        ChangeRequest closed = requestRepository.findById(employeeRequest).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(ChangeRequestStatus.REJECTED);
        assertThat(closed.getResponseMessage()).contains("입금 확인이 되지 않았습니다");
    }

    @Test
    @DisplayName("다른 매장 직원의 요청에는 연결할 수 없고, 충전 신청도 저장되지 않는다")
    void otherStoreRequest_forbidden() {
        Long employeeRequest = employeeDepositRequest();

        assertThatThrownBy(() -> chargeService.requestCharge(otherOwner.getId(), 100_000L, "사유", employeeRequest))
                .extracting("code").isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN);
        assertThat(chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(otherOwner.getId())).isEmpty();
        assertThat(status(employeeRequest)).isEqualTo(ChangeRequestStatus.REQUESTED);
    }

    @Test
    @DisplayName("조건부 승인: 금액을 바꿔 승인하면 바꾼 금액만 지급되고, 신청·승인 금액과 사유가 남으며 직원 요청에도 보인다")
    void approve_adjustedAmount() {
        Long employeeRequest = employeeDepositRequest();
        chargeService.requestCharge(owner.getId(), 500_000L, "다음 주 원두 발주", employeeRequest);
        Long chargeId = onlyCharge().getId();

        chargeService.approveCharge(admin.getId(), chargeId, 300_000L, " 이번 주 입금 확인분만 먼저 반영 ");

        ChargeRequest charge = chargeRepository.findById(chargeId).orElseThrow();
        assertThat(charge.getStatus()).isEqualTo(ChargeStatus.APPROVED);
        assertThat(charge.getAmount()).isEqualTo(500_000L);
        assertThat(charge.getApprovedAmount()).isEqualTo(300_000L);
        assertThat(charge.getAdjustReason()).isEqualTo("이번 주 입금 확인분만 먼저 반영");
        assertThat(accountRepository.findByStoreId(store.getId()).orElseThrow().getBalance()).isEqualTo(300_000L);
        assertThat(requestRepository.findById(employeeRequest).orElseThrow().getResponseMessage())
                .contains("500,000원", "300,000원", "이번 주 입금 확인분만 먼저 반영");
    }

    @Test
    @DisplayName("금액을 바꾸면서 사유가 없거나, 금액이 0 이하·상한 초과면 거절되고 아무것도 지급되지 않는다")
    void approve_adjusted_invalid() {
        chargeService.requestCharge(owner.getId(), 500_000L, "포장재 발주", null);
        Long chargeId = onlyCharge().getId();

        assertThatThrownBy(() -> chargeService.approveCharge(admin.getId(), chargeId, 300_000L, "  "))
                .extracting("code").isEqualTo(ErrorCode.ADJUST_REASON_REQUIRED);
        assertThatThrownBy(() -> chargeService.approveCharge(admin.getId(), chargeId, 0L, "0원"))
                .extracting("code").isEqualTo(ErrorCode.INVALID_AMOUNT);
        assertThatThrownBy(() -> chargeService.approveCharge(admin.getId(), chargeId, 100_000_001L, "오타"))
                .extracting("code").isEqualTo(ErrorCode.INVALID_AMOUNT);

        assertThat(chargeRepository.findById(chargeId).orElseThrow().getStatus()).isEqualTo(ChargeStatus.PENDING);
        assertThat(accountRepository.findByStoreId(store.getId()).map(a -> a.getBalance()).orElse(0L)).isZero();
    }

    @Test
    @DisplayName("같은 금액이면 사유 없이 승인되고, 상세에는 매장 잔액과 같은 매장의 최근 신청이 나온다")
    void approve_sameAmount_andDetail() {
        chargeService.requestCharge(owner.getId(), 200_000L, "첫 신청", null);
        Long first = onlyCharge().getId();
        chargeService.approveCharge(admin.getId(), first, 200_000L, null);
        chargeService.requestCharge(owner.getId(), 100_000L, "두 번째 신청", null);
        Long second = chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(owner.getId()).stream()
                .filter(c -> c.getStatus() == ChargeStatus.PENDING).findFirst().orElseThrow().getId();

        var detail = chargeService.getChargeDetail(second);

        assertThat(chargeRepository.findById(first).orElseThrow().getAdjustReason()).isNull();
        assertThat(detail.getCharge().getAmount()).isEqualTo(100_000L);
        assertThat(detail.getCurrentBalance()).isEqualTo(200_000L);
        assertThat(detail.getRecentCharges()).extracting(r -> r.getId()).containsExactly(first);
    }

    @Test
    @DisplayName("직원은 점주가 손대기 전('접수')의 충전 요청을 취소할 수 있고, 취소된 요청으로는 점주가 본사에 신청할 수 없다")
    void employeeCancel_beforeOwnerActs() {
        Long employeeRequest = employeeDepositRequest();

        changeRequestService.cancel(employee.getId(), employeeRequest);

        assertThat(status(employeeRequest)).isEqualTo(ChangeRequestStatus.CANCELLED);
        assertThatThrownBy(() -> chargeService.requestCharge(owner.getId(), 500_000L, "원두 발주", employeeRequest))
                .extracting("code").isEqualTo(ErrorCode.INVALID_REQUEST_STATUS);
        assertThat(chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(owner.getId())).isEmpty();
    }

    @Test
    @DisplayName("점주가 본사에 신청해 '처리 중'이 된 요청은 직원이 취소할 수 없다")
    void employeeCancel_afterOwnerRequested_forbidden() {
        Long employeeRequest = employeeDepositRequest();
        chargeService.requestCharge(owner.getId(), 500_000L, "원두 발주", employeeRequest);

        assertThatThrownBy(() -> changeRequestService.cancel(employee.getId(), employeeRequest))
                .extracting("code").isEqualTo(ErrorCode.INVALID_REQUEST_STATUS);
        assertThat(status(employeeRequest)).isEqualTo(ChangeRequestStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("다른 사람(같은 매장 점주 포함)은 직원의 요청을 대신 취소할 수 없다")
    void cancel_onlyRequester() {
        Long employeeRequest = employeeDepositRequest();

        assertThatThrownBy(() -> changeRequestService.cancel(owner.getId(), employeeRequest))
                .extracting("code").isEqualTo(ErrorCode.NOT_OWNER);
        assertThat(status(employeeRequest)).isEqualTo(ChangeRequestStatus.REQUESTED);
    }

    @Test
    @DisplayName("거래 내역의 요청자: 충전·결제는 처음 요청한 직원·점주, 본사의 환불·지급은 본사 관리자(이름)")
    void history_showsRequester() {
        makeOwner();
        approve(employeeDepositRequest());                                             // 직원 요청 → 점주 신청
        approve(null);                                                                 // 점주가 직접 신청
        depositService.chargeDeposit(owner.getId(), admin.getId(), null, DepositDto.ChargeRequest.builder().amount(10L).description("지급").build(), DepositSource.manual());
        depositService.deductDeposit(employee.getId(), owner.getId(), 10L, "직원 발주", DepositSource.manual());   // 점주가 승인한 직원 발주
        depositService.deductDeposit(owner.getId(), owner.getId(), 10L, "점주 발주", DepositSource.manual());
        depositService.refundDeposit(employee.getId(), admin.getId(), DepositDto.RefundRequest.builder().amount(10L).description("환불").build(), DepositSource.manual());

        assertThat(requesters()).containsExactly("직원(dc-emp)", "점주(dc-owner)", "본사 관리자(dc-admin)",
                "직원(dc-emp)", "점주(dc-owner)", "본사 관리자(dc-admin)");
        assertThat(depositEmpService.getMyDepositHistory(employee.getId(), Pageable.ofSize(10)).getHistories().getContent())
                .extracting(HistoryItem::getRequester).hasSize(6).contains("본사 관리자(dc-admin)");
    }

    @Test
    @DisplayName("요청자를 저장하기 전의 거래는 시작할 때 발주·충전 신청(원래 건 칸)을 보고 채우고, 설명 글이 달라도 같으며, 본사가 한 거래는 그대로 둔다")
    void backfill_fillsOldHistories() {
        makeOwner();
        OrderRequest order = f.tx.execute(t -> orderRepository.save(OrderRequest.builder()
                .requestUser(employee).status(OrderStatus.ORDERED).totalPrice(10L).build()));
        try {
            approve(employeeDepositRequest());
            approve(null);
            depositService.chargeDeposit(owner.getId(), admin.getId(), null, DepositDto.ChargeRequest.builder().amount(10L).description("지급").build(), DepositSource.manual());
            depositService.deductDeposit(employee.getId(), owner.getId(), 10L, "점주 승인 결제", DepositSource.orderPayment(order.getId()));
            // 설명 글도 바꿔 둔다: 요청자는 설명이 아니라 원래 건 칸으로 찾아야 한다
            // (설명에서 번호를 찾던 쿼리는 MySQL 정렬 방식이 섞이면 실패했다. H2는 그 오류를 재현하지 못해 이렇게 확인한다)
            f.tx.executeWithoutResult(t -> histories().forEach(h -> {
                ReflectionTestUtils.setField(h, "requestedBy", null);
                ReflectionTestUtils.setField(h, "description", "문구를 바꾼 거래");
            }));
            assertThat(requesters()).containsExactly("본사 관리자(dc-admin)", "본사 관리자(dc-admin)", "본사 관리자(dc-admin)", "점주(dc-owner)");

            backfillRunner.run(null);
            backfillRunner.run(null);

            assertThat(requesters()).containsExactly("직원(dc-emp)", "점주(dc-owner)", "본사 관리자(dc-admin)", "직원(dc-emp)");
        } finally {
            f.tx.executeWithoutResult(t -> orderRepository.deleteById(order.getId()));
        }
    }

    private void makeOwner() {
        f.tx.executeWithoutResult(t -> userRoleRepository.save(UserRole.builder().user(owner)
                .role(roleRepository.findByRoleName("ROLE_OWNER")
                        .orElseGet(() -> roleRepository.save(Role.builder().roleName("ROLE_OWNER").build()))).build()));
    }

    @Test
    @DisplayName("직원 요청 하나에 본사 충전 신청을 두 번 연결할 수 없다")
    void linkedRequest_secondBankChargeBlocked() {
        Long employeeRequest = employeeDepositRequest();
        chargeService.requestCharge(owner.getId(), 500_000L, "원두 발주", employeeRequest);

        assertThatThrownBy(() -> chargeService.requestCharge(owner.getId(), 500_000L, "원두 발주", employeeRequest))
                .extracting("resultCode").isEqualTo(ErrorCode.DEPOSIT_CHARGE_ALREADY_LINKED.name());
        onlyCharge();
    }

    @Test
    @DisplayName("본사 승인을 기다리는 신청이 연결된 직원 요청으로는 카드 결제창을 열 수 없다")
    void linkedRequest_cardBlockedWhileBankPending() {
        Long employeeRequest = employeeDepositRequest();
        chargeService.requestCharge(owner.getId(), 500_000L, "원두 발주", employeeRequest);

        assertThatThrownBy(() -> cardChargeService.prepare(owner.getId(), 500_000L, employeeRequest))
                .extracting("resultCode").isEqualTo(ErrorCode.DEPOSIT_CHARGE_ALREADY_LINKED.name());
    }

    @Test
    @DisplayName("결제창을 연 사이 같은 요청으로 본사 신청을 하면, 카드 승인을 결제사에 보내기 전에 막는다 (돈이 나가지 않는다)")
    void linkedRequest_cardConfirmBlockedAfterBankRequest() {
        Long employeeRequest = employeeDepositRequest();
        String orderId = cardChargeService.prepare(owner.getId(), 500_000L, employeeRequest).getOrderId();
        chargeService.requestCharge(owner.getId(), 500_000L, "원두 발주", employeeRequest);

        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), "pay_link_1", orderId, 500_000L))
                .extracting("resultCode").isEqualTo(ErrorCode.DEPOSIT_CHARGE_ALREADY_LINKED.name());
        org.mockito.Mockito.verify(gateway, org.mockito.Mockito.never())
                .confirm(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyLong());
        assertThat(cardChargeRepository.findByOrderId(orderId).orElseThrow().getStatus()).isEqualTo(CardChargeStatus.READY);
    }

    @Test
    @DisplayName("같은 직원 요청으로 결제창을 두 번 열어도 카드 충전은 한 번만 된다")
    void linkedRequest_twoCardWindows_chargesOnce() {
        Long employeeRequest = employeeDepositRequest();
        String first = cardChargeService.prepare(owner.getId(), 500_000L, employeeRequest).getOrderId();
        String second = cardChargeService.prepare(owner.getId(), 500_000L, employeeRequest).getOrderId();

        cardChargeService.confirm(owner.getId(), "pay_link_a", first, 500_000L);
        assertThat(status(employeeRequest)).isEqualTo(ChangeRequestStatus.DONE);
        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), "pay_link_b", second, 500_000L))
                .isInstanceOf(com.jstudy.inout.common.exception.InoutException.class);

        org.mockito.Mockito.verify(gateway, org.mockito.Mockito.times(1))
                .confirm(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyLong());
        assertThat(accountRepository.findByStoreId(store.getId()).orElseThrow().getBalance()).isEqualTo(500_000L);
    }

    @Test
    @DisplayName("신청한 뒤 점주 소속이 바뀌어도, 승인하면 신청한 때의 매장에 넣는다")
    void approve_goesToStoreAtRequestTime() {
        chargeService.requestCharge(owner.getId(), 300_000L, "포장재 발주", null);
        moveOwnerTo(otherStore);
        try {
            chargeService.approveCharge(admin.getId(), onlyCharge().getId());

            assertThat(accountRepository.findByStoreId(store.getId()).orElseThrow().getBalance()).isEqualTo(300_000L);
            assertThat(accountRepository.findByStoreId(otherStore.getId())).isEmpty();
        } finally {
            moveOwnerTo(store);
        }
    }

    @Test
    @DisplayName("카드 결제 뒤 점주 소속이 바뀌어도, 결제한 매장에 넣는다")
    void cardCharge_goesToStoreAtPaymentTime() {
        String orderId = cardChargeService.prepare(owner.getId(), 200_000L, null).getOrderId();
        // 결제창에서 돌아오기 전에 소속이 바뀐 경우 — 매장 확인(CROSS_STORE_FORBIDDEN)을 피해 완료 단계만 따로 본다
        f.tx.executeWithoutResult(t -> {
            com.jstudy.inout.payment.entity.CardCharge c = cardChargeRepository.findByOrderId(orderId).orElseThrow();
            c.startConfirm("pay_store_1");
        });
        moveOwnerTo(otherStore);
        try {
            cardChargeTx.complete(orderId, new PaymentApproval(200_000L, "카드", "4330********123*", LocalDateTime.now(), null));

            assertThat(accountRepository.findByStoreId(store.getId()).orElseThrow().getBalance()).isEqualTo(200_000L);
            assertThat(accountRepository.findByStoreId(otherStore.getId())).isEmpty();
        } finally {
            moveOwnerTo(store);
        }
    }

    @Autowired private com.jstudy.inout.payment.service.CardChargeTxService cardChargeTx;

    private void moveOwnerTo(Store target) {
        f.tx.executeWithoutResult(t -> {
            User u = userRepository.findById(owner.getId()).orElseThrow();
            u.updateInfo(u.getPhone(), storeRepository.findById(target.getId()).orElseThrow());
        });
    }

    /** 점주가 본사에 신청하고 본사가 바로 승인한다 */
    private void approve(Long employeeRequest) {
        chargeService.requestCharge(owner.getId(), 100_000L, "발주", employeeRequest);
        chargeService.approveCharge(admin.getId(), chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(owner.getId()).stream()
                .filter(c -> c.getStatus() == ChargeStatus.PENDING).findFirst().orElseThrow().getId());
    }

    private List<DepositHistory> histories() {
        return depositHistoryRepository.findByDepositAccountIdOrderByCreatedAtDesc(
                accountRepository.findByStoreId(store.getId()).orElseThrow().getId(), Pageable.unpaged()).getContent();
    }

    /** 점주 화면의 요청자, 먼저 생긴 거래부터 */
    private List<String> requesters() {
        return depositEmpService.getStoreDepositHistory(store.getId(), Pageable.ofSize(10)).getHistories().stream()
                .sorted(Comparator.comparing(HistoryItem::getId)).map(HistoryItem::getRequester).toList();
    }

    private Long employeeDepositRequest() {
        Long id = changeRequestService.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(ChangeRequestCategory.DEPOSIT_CHARGE).amount(500_000L)
                .title("예치금 충전 요청").content("다음 주 발주").build(), null);
        requestIds.add(id);
        return id;
    }

    private ChangeRequestStatus status(Long requestId) {
        return requestRepository.findById(requestId).orElseThrow().getStatus();
    }

    private ChargeRequest onlyCharge() {
        List<ChargeRequest> charges = chargeRepository.findAllByRequestUser_IdOrderByRequestDateDesc(owner.getId());
        assertThat(charges).hasSize(1);
        return charges.get(0);
    }
}
