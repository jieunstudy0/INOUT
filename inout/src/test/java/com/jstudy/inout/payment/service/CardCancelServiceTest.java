package com.jstudy.inout.payment.service;

import com.jstudy.inout.payment.entity.DepositSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.payment.dto.CardCancelDto;
import com.jstudy.inout.payment.dto.CardChargeDto;
import com.jstudy.inout.payment.entity.CardCancelStatus;
import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.gateway.PaymentApproval;
import com.jstudy.inout.payment.gateway.PaymentCancelResult;
import com.jstudy.inout.payment.gateway.PaymentGateway;
import com.jstudy.inout.payment.gateway.PaymentGatewayException;
import com.jstudy.inout.payment.gateway.PaymentLookup;
import com.jstudy.inout.payment.repository.CardChargeCancelRepository;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 카드 충전 취소(환불) — 돈이 걸린 실패 경우들.
 * 50,000원을 카드로 충전해 예치금이 60,000원인 상태에서 시작한다. 결제사는 가짜(MockBean)로 바꿔 취소·거절·응답 없음을 만든다.
 */
@SpringBootTest
@ActiveProfiles("test")
class CardCancelServiceTest {

    private static final long INITIAL_BALANCE = 10_000L;
    private static final long CHARGED = 50_000L;
    private static final String PAYMENT_KEY = "pay_cancel_key_1";

    @MockBean private MailComponent mailComponent;
    @MockBean private PaymentGateway gateway;
    @SpyBean private DepositService depositService;

    @Autowired private CardChargeService cardChargeService;
    @Autowired private CardCancelService cardCancelService;
    @Autowired private DepositHistoryDetailService historyDetailService;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private DepositAccountRepository depositAccountRepository;
    @Autowired private DepositHistoryRepository depositHistoryRepository;
    @Autowired private CardChargeRepository cardChargeRepository;
    @Autowired private CardChargeCancelRepository cancelRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private Store store;
    private Store otherStore;
    private User owner;
    private User otherOwner;
    private User admin;
    private DepositAccount account;
    private String orderId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        tx.executeWithoutResult(s -> {
            store = storeRepository.save(Store.builder().name("취소매장-" + suffix).address("서울시 " + suffix).build());
            otherStore = storeRepository.save(Store.builder().name("다른매장-" + suffix).address("부산시 " + suffix).build());
            owner = userRepository.save(user("cancel-owner-" + suffix, store));
            otherOwner = userRepository.save(user("cancel-other-" + suffix, otherStore));
            admin = userRepository.save(user("cancel-admin-" + suffix, null));
            account = depositAccountRepository.save(DepositAccount.builder().store(store).balance(INITIAL_BALANCE).build());
        });
        when(gateway.clientKey()).thenReturn("test_gck_dummy");
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenAnswer(inv -> new PaymentApproval(inv.getArgument(2), "카드", "4330********123*", LocalDateTime.now(), null));
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), CHARGED, null);
        cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), CHARGED);
        orderId = p.getOrderId();
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(s -> {
            List<CardCharge> charges = cardChargeRepository.findAll().stream()
                    .filter(c -> c.getStore().getId().equals(store.getId())).toList();
            cancelRepository.deleteAll(cancelRepository.findAll().stream()
                    .filter(c -> c.getStore().getId().equals(store.getId())).toList());
            depositHistoryRepository.deleteAll(histories());
            cardChargeRepository.deleteAll(charges);
            depositAccountRepository.deleteById(account.getId());
            userRepository.deleteAllById(List.of(owner.getId(), otherOwner.getId(), admin.getId()));
            storeRepository.deleteAllById(List.of(store.getId(), otherStore.getId()));
        });
    }

    @Test
    @DisplayName("본사가 승인하면 예치금에서 빼고 그 금액만 카드 결제를 일부 취소한다")
    void approve_deductsAndPartiallyCancels() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "잘못 충전");
        assertThat(balance()).as("요청만으로는 돈이 움직이지 않는다").isEqualTo(INITIAL_BALANCE + CHARGED);

        CardCancelDto.Item done = cardCancelService.approve(admin.getId(), req.getId());

        assertThat(done.getStatus()).isEqualTo(CardCancelStatus.DONE);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(cancelledAmount()).isEqualTo(20_000L);
        assertThat(histories()).extracting(DepositHistory::getType).contains(TransactionType.CARD_CANCEL);
        verify(gateway).cancel(eq(PAYMENT_KEY), anyString(), eq(20_000L), eq("card-cancel-" + req.getId()));

        CardCancelDto.Detail detail = cardCancelService.adminDetail(req.getId());
        assertThat(detail.getCancelApprovedAt()).as("승인한 때").isNotNull();
        assertThat(detail.getDeducted().getAmount()).isEqualTo(20_000L);
        assertThat(detail.getDeducted().getBalanceAfter()).isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(detail.getGatewayAttempts()).isEqualTo(1);
        assertThat(detail.getCanceledAt()).as("결제사가 응답을 비워도 끝난 때는 남긴다").isNotNull();
        assertThat(detail.getReverted()).isNull();

        // 예치금 거래 상세: 뺀 거래에서 취소 요청과 원래 카드 결제를 찾는다
        Long deductedId = histories().stream().filter(h -> h.getType() == TransactionType.CARD_CANCEL).findFirst().orElseThrow().getId();
        var history = historyDetailService.forAdmin(deductedId);
        assertThat(history.getSource()).isEqualTo(com.jstudy.inout.payment.dto.DepositHistoryDetailDto.Source.CARD_CANCEL);
        assertThat(history.getSummary()).contains("카드 결제도 취소됐습니다");
        assertThat(history.getSections()).extracting(s -> s.getTitle()).containsExactly("카드 충전 취소 요청", "원래 카드 결제");
        assertThat(history.getSections().get(0).getRows().get(0).getLink()).isEqualTo("/admin/deposit/card-cancels/" + req.getId());
        assertThat(history.getSteps()).extracting(s -> s.getLabel())
                .containsExactly("카드 결제", "점주가 취소 요청", "본사 승인, 예치금에서 뺌", "카드 결제 취소 완료");
        assertThat(history.getSteps().get(2).isCurrent()).isTrue();
        assertThat(historyDetailService.forStore(deductedId, store.getId()).getSections().get(0).getRows().get(0).getLink()).isNull();
    }

    @Test
    @DisplayName("나눠서 취소할 수 있고, 결제 금액을 넘겨 취소할 수는 없다")
    void partialCancels_cannotExceedCharged() {
        cardCancelService.approve(admin.getId(), cardCancelService.request(owner.getId(), orderId, 20_000L, "일부").getId());
        cardCancelService.approve(admin.getId(), cardCancelService.request(owner.getId(), orderId, 30_000L, "나머지").getId());

        assertThat(cancelledAmount()).isEqualTo(CHARGED);
        assertThatThrownBy(() -> cardCancelService.request(owner.getId(), orderId, 1L, "더"))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("CARD_CANCEL_AMOUNT_INVALID");
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
    }

    @Test
    @DisplayName("결제 금액보다 많이 요청하면 막는다")
    void request_overCharged() {
        assertThatThrownBy(() -> cardCancelService.request(owner.getId(), orderId, CHARGED + 1, "많이"))
                .extracting("resultCode").isEqualTo("CARD_CANCEL_AMOUNT_INVALID");
    }

    @Test
    @DisplayName("지금 예치금보다 많이 요청하면 막는다 (이미 쓴 돈은 돌려받을 수 없다)")
    void request_overBalance() {
        depositService.deductDeposit(owner.getId(), owner.getId(), 45_000L, "발주 결제", DepositSource.manual());   // 잔액 15,000원

        assertThatThrownBy(() -> cardCancelService.request(owner.getId(), orderId, 20_000L, "환불"))
                .extracting("resultCode").isEqualTo("INSUFFICIENT_BALANCE");
    }

    @Test
    @DisplayName("한 결제에 끝나지 않은 취소 요청은 하나만 둔다")
    void request_onlyOneActive() {
        cardCancelService.request(owner.getId(), orderId, 10_000L, "첫 요청");

        assertThatThrownBy(() -> cardCancelService.request(owner.getId(), orderId, 10_000L, "두 번째"))
                .extracting("resultCode").isEqualTo("CARD_CANCEL_ALREADY_REQUESTED");
    }

    @Test
    @DisplayName("요청 뒤 예치금을 써서 모자라면 승인을 막고, 카드 쪽은 건드리지 않는다")
    void approve_balanceSpentAfterRequest() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 50_000L, "전액");
        depositService.deductDeposit(owner.getId(), owner.getId(), 30_000L, "발주 결제", DepositSource.manual());   // 잔액 30,000원

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("INSUFFICIENT_BALANCE");

        verify(gateway, never()).cancel(anyString(), anyString(), anyLong(), anyString());
        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.REQUESTED);
        assertThat(balance()).isEqualTo(30_000L);
    }

    @Test
    @DisplayName("결제사가 취소를 거절하면 먼저 줄였던 예치금을 되돌린다")
    void approve_declined_restoresDeposit() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doThrow(new PaymentGatewayException("NOT_CANCELABLE_PAYMENT", "취소할 수 없는 결제입니다.", true))
                .when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("CARD_CANCEL_FAILED");

        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.FAILED);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED);
        assertThat(cancelledAmount()).isZero();

        CardCancelDto.Detail detail = cardCancelService.adminDetail(req.getId());
        assertThat(detail.getFailCode()).isEqualTo("NOT_CANCELABLE_PAYMENT");
        assertThat(detail.getDeducted().getBalanceAfter()).isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(detail.getReverted().getAmount()).as("되돌린 기록이 남는다").isEqualTo(20_000L);
        assertThat(detail.getReverted().getBalanceAfter()).isEqualTo(INITIAL_BALANCE + CHARGED);

        Long revertedId = histories().stream().filter(h -> h.getType() == TransactionType.CARD_CANCEL_REVERT).findFirst().orElseThrow().getId();
        var history = historyDetailService.forStore(revertedId, store.getId());
        assertThat(history.getSummary()).contains("거절");
        assertThat(history.getSteps()).filteredOn(s -> s.isCurrent()).extracting(s -> s.getLabel()).containsExactly("뺀 예치금을 되돌림");
        assertThat(history.getSteps()).extracting(s -> s.getNote()).contains("취소할 수 없는 결제입니다.");
        assertThat(history.getSteps()).extracting(s -> s.getLabel()).as("거절한 뒤에 되돌린다")
                .endsWith("결제사가 취소를 거절", "뺀 예치금을 되돌림");
    }

    @Test
    @DisplayName("결제사 응답을 못 받으면 '취소 중'에 두고, 다시 승인하면 예치금은 한 번만 빼고 마무리한다")
    void approve_unknownThenRetry_deductsOnce() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false))
                .doReturn(new PaymentCancelResult(LocalDateTime.of(2026, 12, 8, 10, 30), "tx_retry"))
                .when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.CANCELLING);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        CardCancelDto.Detail waiting = cardCancelService.adminDetail(req.getId());
        assertThat(waiting.getGatewayAttempts()).isEqualTo(1);
        assertThat(waiting.getLastAttemptError()).contains("NETWORK_ERROR");

        cardCancelService.approve(admin.getId(), req.getId());

        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.DONE);
        assertThat(balance()).as("두 번 빼지 않는다").isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(cancelledAmount()).isEqualTo(20_000L);
        verify(gateway, times(2)).cancel(eq(PAYMENT_KEY), anyString(), eq(20_000L), eq("card-cancel-" + req.getId()));
        CardCancelDto.Detail done = cardCancelService.adminDetail(req.getId());
        assertThat(done.getGatewayAttempts()).as("다시 누른 것도 센다").isEqualTo(2);
        assertThat(done.getTransactionKey()).isEqualTo("tx_retry");
        assertThat(done.getCanceledAt()).isEqualTo(LocalDateTime.of(2026, 12, 8, 10, 30));
    }

    @Test
    @DisplayName("본사가 동시에 두 번 승인해도 예치금은 한 번만 빠진다")
    void approve_concurrent_deductsOnce() throws Exception {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doReturn(new PaymentCancelResult(LocalDateTime.now(), "tx_once")).when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return cardCancelService.approve(admin.getId(), req.getId());
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            try {
                f.get(30, TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // 한쪽이 잠금 대기 뒤 이미 끝난 요청을 보고 그대로 돌아오거나 실패해도 된다 — 돈이 한 번만 움직였는지만 본다
            }
        }
        pool.shutdown();

        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(cancelledAmount()).isEqualTo(20_000L);
        assertThat(histories()).filteredOn(h -> h.getType() == TransactionType.CARD_CANCEL).hasSize(1);
    }

    @Test
    @DisplayName("반려하면 돈은 그대로이고, 반려한 요청은 승인할 수 없다")
    void reject_thenApproveRejected() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");

        assertThatThrownBy(() -> cardCancelService.reject(admin.getId(), req.getId(), " "))
                .extracting("resultCode").isEqualTo("REJECT_REASON_REQUIRED");
        cardCancelService.reject(admin.getId(), req.getId(), "이미 발주에 쓴 금액");

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("ALREADY_PROCESSED");
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED);
        verify(gateway, never()).cancel(anyString(), anyString(), anyLong(), anyString());
    }

    @Test
    @DisplayName("다른 매장 점주는 우리 매장 결제의 취소를 요청하거나 거둘 수 없다")
    void otherStore_forbidden() {
        assertThatThrownBy(() -> cardCancelService.request(otherOwner.getId(), orderId, 10_000L, "남의 것"))
                .extracting("resultCode").isEqualTo("CROSS_STORE_FORBIDDEN");

        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 10_000L, "환불");
        assertThatThrownBy(() -> cardCancelService.withdraw(otherOwner.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("CROSS_STORE_FORBIDDEN");

        cardCancelService.withdraw(owner.getId(), req.getId());
        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.WITHDRAWN);
        // 거둔 뒤에는 새로 요청할 수 있다
        cardCancelService.request(owner.getId(), orderId, 10_000L, "다시");
    }

    @Test
    @DisplayName("다른 승인이 결제사 응답을 기다리는 중이면 같은 취소를 또 보내지 않는다 — 409(처리 중)를 거절로 오해해 예치금을 되돌리지 않게")
    void approve_whileFirstInFlight_secondWaits() throws Exception {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        CountDownLatch firstInFlight = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(gateway.cancel(anyString(), anyString(), anyLong(), anyString())).thenAnswer(inv -> {
            firstInFlight.countDown();
            release.await(10, TimeUnit.SECONDS);   // 결제사가 처리하는 중 (결국 성공)
            return new PaymentCancelResult(LocalDateTime.now(), "tx_first");
        });
        ExecutorService pool = Executors.newSingleThreadExecutor();
        Future<CardCancelDto.Item> first = pool.submit(() -> cardCancelService.approve(admin.getId(), req.getId()));
        assertThat(firstInFlight.await(10, TimeUnit.SECONDS)).isTrue();

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("CARD_CANCEL_IN_PROGRESS");

        release.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS).getStatus()).isEqualTo(CardCancelStatus.DONE);
        pool.shutdown();
        verify(gateway, times(1)).cancel(anyString(), anyString(), anyLong(), anyString());
        assertThat(balance()).as("카드로 돌려준 만큼만 빠진다").isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(cancelledAmount()).isEqualTo(20_000L);
        assertThat(histories()).filteredOn(h -> h.getType() == TransactionType.CHARGE).hasSize(1);   // 되돌림 기록 없음
    }

    @Test
    @DisplayName("거절 응답이어도 결제사 기록상 취소됐으면 예치금을 되돌리지 않고 완료로 닫는다")
    void approve_declinedButCancelledAtGateway_finishes() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doThrow(new PaymentGatewayException("NOT_CANCELABLE_AMOUNT", "취소 할 수 없는 금액 입니다.", true))
                .when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());
        when(gateway.lookup(PAYMENT_KEY)).thenReturn(Optional.of(lookup(CHARGED - 20_000L,
                new PaymentLookup.Cancel(20_000L, LocalDateTime.of(2026, 12, 10, 9, 0), "tx_real"))));

        CardCancelDto.Item done = cardCancelService.approve(admin.getId(), req.getId());

        assertThat(done.getStatus()).isEqualTo(CardCancelStatus.DONE);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(cancelledAmount()).isEqualTo(20_000L);
        assertThat(cardCancelService.adminDetail(req.getId()).getTransactionKey()).isEqualTo("tx_real");
    }

    @Test
    @DisplayName("거절 응답이고 결제사 남은 금액도 그대로면 그때 예치금을 되돌린다")
    void approve_declinedAndNotCancelled_reverts() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doThrow(new PaymentGatewayException("NOT_CANCELABLE_PAYMENT", "취소 할 수 없는 결제 입니다.", true))
                .when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());
        when(gateway.lookup(PAYMENT_KEY)).thenReturn(Optional.of(lookup(CHARGED)));

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("CARD_CANCEL_FAILED");
        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.FAILED);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED);
    }

    @Test
    @DisplayName("결제 조회가 응답 없이 실패하면 거절 응답이어도 되돌리지 않고 '취소 중'에 둔다")
    void approve_declinedAndLookupUnknown_staysCancelling() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doThrow(new PaymentGatewayException("NOT_CANCELABLE_AMOUNT", "취소 할 수 없는 금액 입니다.", true))
                .when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());
        when(gateway.lookup(PAYMENT_KEY)).thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false));

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.CANCELLING);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
    }

    @Test
    @DisplayName("결제 조회도 '그런 결제 없음'으로 거절하면 취소됐을 수 없으니 예치금을 되돌린다")
    void approve_declinedAndPaymentNotFound_reverts() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doThrow(new PaymentGatewayException("NOT_FOUND_PAYMENT", "존재하지 않는 결제 정보 입니다.", true))
                .when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());
        when(gateway.lookup(PAYMENT_KEY)).thenThrow(new PaymentGatewayException("NOT_FOUND_PAYMENT", "존재하지 않는 결제 정보 입니다.", true));

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("CARD_CANCEL_FAILED");
        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.FAILED);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED);
        // 되돌린 돈은 충전이 아니라 '되돌림'으로 남는다 — 이번 달 충전에 더해지지 않게
        assertThat(histories()).filteredOn(h -> h.getType() == TransactionType.CARD_CANCEL_REVERT).hasSize(1);
        assertThat(histories()).filteredOn(h -> h.getType() == TransactionType.CHARGE).hasSize(1);   // 처음 카드 충전 하나뿐
    }

    @Test
    @DisplayName("결제사 남은 금액이 예상과 다르면 되돌리지도 완료하지도 않고 '취소 중'에 두어 사람이 확인하게 한다")
    void approve_gatewayBalanceUnexpected_staysCancelling() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doThrow(new PaymentGatewayException("NOT_CANCELABLE_AMOUNT", "취소 할 수 없는 금액 입니다.", true))
                .when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());
        when(gateway.lookup(PAYMENT_KEY)).thenReturn(Optional.of(lookup(12_345L)));

        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        assertThat(status(req.getId())).isEqualTo(CardCancelStatus.CANCELLING);
        assertThat(balance()).as("되돌리지 않는다").isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(cardCancelService.adminDetail(req.getId()).getLastAttemptError()).contains("확인이 필요");
    }

    @Test
    @DisplayName("'취소 중'을 다시 누를 때 결제사 기록상 이미 취소됐으면 취소를 또 보내지 않는다 (멱등성 키가 만료돼도 두 번 취소되지 않게)")
    void approve_resumedAlreadyCancelled_doesNotCancelAgain() {
        CardCancelDto.Item req = cardCancelService.request(owner.getId(), orderId, 20_000L, "환불");
        doThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false))
                .when(gateway).cancel(anyString(), anyString(), anyLong(), anyString());
        assertThatThrownBy(() -> cardCancelService.approve(admin.getId(), req.getId()))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        when(gateway.lookup(PAYMENT_KEY)).thenReturn(Optional.of(lookup(CHARGED - 20_000L,
                new PaymentLookup.Cancel(20_000L, LocalDateTime.of(2026, 12, 10, 9, 0), "tx_lost"))));

        CardCancelDto.Item done = cardCancelService.approve(admin.getId(), req.getId());

        assertThat(done.getStatus()).isEqualTo(CardCancelStatus.DONE);
        verify(gateway, times(1)).cancel(anyString(), anyString(), anyLong(), anyString());
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + CHARGED - 20_000L);
        assertThat(cancelledAmount()).isEqualTo(20_000L);
    }

    private static PaymentLookup lookup(long balanceAmount, PaymentLookup.Cancel... cancels) {
        return new PaymentLookup("ignored", balanceAmount == CHARGED ? "DONE" : "PARTIAL_CANCELED", CHARGED, balanceAmount,
                new PaymentApproval(CHARGED, "카드", "4330********123*", LocalDateTime.now(), null), List.of(cancels));
    }

    private long balance() {
        return tx.execute(s -> depositAccountRepository.findById(account.getId()).orElseThrow().getBalance());
    }

    private long cancelledAmount() {
        return tx.execute(s -> cardChargeRepository.findByOrderId(orderId).orElseThrow().getCancelledAmount());
    }

    private CardCancelStatus status(Long cancelId) {
        return tx.execute(s -> cancelRepository.findById(cancelId).orElseThrow().getStatus());
    }

    private List<DepositHistory> histories() {
        return depositHistoryRepository
                .findByDepositAccountIdOrderByCreatedAtDesc(account.getId(), Pageable.unpaged()).getContent();
    }

    private static User user(String emailPrefix, Store store) {
        return User.builder()
                .email(emailPrefix + "@inout-test.com")
                .password("encoded")
                .name("점주")
                .phone("010-1111-2222")
                .birthday(LocalDate.of(1990, 1, 1))
                .store(store)
                .build();
    }
}
