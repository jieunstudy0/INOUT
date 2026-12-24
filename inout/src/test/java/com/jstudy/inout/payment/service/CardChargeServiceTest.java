package com.jstudy.inout.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
import com.jstudy.inout.payment.dto.CardChargeDto;
import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.CardChargeStatus;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.gateway.PaymentApproval;
import com.jstudy.inout.payment.gateway.PaymentGateway;
import com.jstudy.inout.payment.gateway.PaymentGatewayException;
import com.jstudy.inout.payment.gateway.PaymentLookup;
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
import java.util.concurrent.CyclicBarrier;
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
 * 점주 예치금 카드 충전 — 돈이 걸린 실패 경우들.
 * 결제사는 가짜(MockBean)로 바꿔 승인·거절·응답 없음을 만든다.
 */
@SpringBootTest
@ActiveProfiles("test")
class CardChargeServiceTest {

    private static final long INITIAL_BALANCE = 10_000L;
    private static final long AMOUNT = 50_000L;
    private static final String PAYMENT_KEY = "pay_test_key_1";

    @MockBean private MailComponent mailComponent;
    @MockBean private PaymentGateway gateway;
    @SpyBean private DepositService depositService;

    @Autowired private CardChargeService cardChargeService;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private DepositAccountRepository depositAccountRepository;
    @Autowired private DepositHistoryRepository depositHistoryRepository;
    @Autowired private CardChargeRepository cardChargeRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private Store store;
    private Store otherStore;
    private User owner;
    private User otherOwner;
    private DepositAccount account;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        tx.executeWithoutResult(s -> {
            store = storeRepository.save(Store.builder().name("카드매장-" + suffix).address("서울시 " + suffix).build());
            otherStore = storeRepository.save(Store.builder().name("다른매장-" + suffix).address("부산시 " + suffix).build());
            owner = userRepository.save(user("card-owner-" + suffix, store));
            otherOwner = userRepository.save(user("card-other-" + suffix, otherStore));
            account = depositAccountRepository.save(DepositAccount.builder().store(store).balance(INITIAL_BALANCE).build());
        });
        when(gateway.clientKey()).thenReturn("test_gck_dummy");
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenAnswer(inv -> approval(inv.getArgument(2)));
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(s -> {
            depositHistoryRepository.deleteAll(histories());
            cardChargeRepository.deleteAll(cardChargeRepository.findAll().stream()
                    .filter(c -> c.getStore().getId().equals(store.getId())).toList());
            depositAccountRepository.deleteById(account.getId());
            userRepository.deleteAllById(List.of(owner.getId(), otherOwner.getId()));
            storeRepository.deleteAllById(List.of(store.getId(), otherStore.getId()));
        });
    }

    @Test
    @DisplayName("승인되면 저장해 둔 금액만큼 예치금에 바로 더한다")
    void confirm_chargesDeposit() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);

        CardChargeDto.Result r = cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT);

        assertThat(r.getStatus()).isEqualTo(CardChargeStatus.DONE);
        assertThat(r.getBalance()).isEqualTo(INITIAL_BALANCE + AMOUNT);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + AMOUNT);
        assertThat(histories()).extracting(DepositHistory::getType).containsExactly(TransactionType.CHARGE);
        verify(gateway).confirm(PAYMENT_KEY, p.getOrderId(), AMOUNT);
    }

    @Test
    @DisplayName("결제창 주소의 금액을 바꿔 보내면 결제사에 승인 요청도 하지 않는다")
    void confirm_amountTampered() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);

        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), 100L))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("CARD_PAYMENT_AMOUNT_MISMATCH");
        verify(gateway, never()).confirm(anyString(), anyString(), anyLong());
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
        assertThat(status(p.getOrderId())).isEqualTo(CardChargeStatus.READY);
    }

    @Test
    @DisplayName("성공 화면을 새로고침해 같은 결제가 다시 와도 한 번만 충전된다")
    void confirm_twice_chargesOnce() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT);

        CardChargeDto.Result again = cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT);

        assertThat(again.getStatus()).isEqualTo(CardChargeStatus.DONE);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + AMOUNT);
        verify(gateway, times(1)).confirm(anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("같은 결제 승인이 동시에 두 번 와도 한 번만 충전된다")
    void confirm_concurrent_chargesOnce() throws Exception {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    return cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT).getStatus().name();
                } catch (InoutException e) {
                    return e.getResultCode();
                }
            }));
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        for (Future<String> f : results) {
            assertThat(f.get()).isEqualTo("DONE");
        }
        assertThat(balance()).as("충전은 한 번만").isEqualTo(INITIAL_BALANCE + AMOUNT);
        assertThat(histories()).hasSize(1);
    }

    @Test
    @DisplayName("카드사가 거절하면 실패로 남기고 예치금은 그대로다")
    void confirm_declined() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenThrow(new PaymentGatewayException("REJECT_CARD_COMPANY", "카드 한도가 부족합니다.", true));

        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("CARD_PAYMENT_FAILED");
        assertThat(status(p.getOrderId())).isEqualTo(CardChargeStatus.FAILED);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
    }

    @Test
    @DisplayName("결제사 응답을 받지 못하면 '승인 중'으로 두고, 다시 확인하면 그때 한 번만 충전한다")
    void confirm_unknown_thenRetry() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false))
                .thenAnswer(inv -> approval(inv.getArgument(2)));

        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        assertThat(status(p.getOrderId())).isEqualTo(CardChargeStatus.CONFIRMING);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);

        CardChargeDto.Result retried = cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT);

        assertThat(retried.getStatus()).isEqualTo(CardChargeStatus.DONE);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + AMOUNT);
    }

    @Test
    @DisplayName("승인 뒤 예치금에 더하지 못하면 결제를 취소하고 실패로 남긴다")
    void confirm_reflectFails_cancelsPayment() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        doThrow(new IllegalStateException("DB 오류"))
                .when(depositService).chargeStore(any(), anyLong(), anyLong(), anyLong(), anyLong(), any(), any());

        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("CARD_CHARGE_REFLECT_FAILED");
        verify(gateway).cancel(eq(PAYMENT_KEY), anyString(), isNull(), anyString());
        assertThat(status(p.getOrderId())).isEqualTo(CardChargeStatus.FAILED);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
    }

    @Test
    @DisplayName("다른 매장 점주는 남의 충전 주문을 승인할 수 없다")
    void confirm_otherStore() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);

        assertThatThrownBy(() -> cardChargeService.confirm(otherOwner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .isInstanceOf(InoutException.class)
                .extracting("resultCode").isEqualTo("CROSS_STORE_FORBIDDEN");
        verify(gateway, never()).confirm(anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("카드 충전 금액은 1천 원 이상 1천만 원 이하만 주문을 만든다")
    void prepare_amountLimit() {
        assertThatThrownBy(() -> cardChargeService.prepare(owner.getId(), 999L, null))
                .extracting("resultCode").isEqualTo("INVALID_AMOUNT");
        assertThatThrownBy(() -> cardChargeService.prepare(owner.getId(), 10_000_001L, null))
                .extracting("resultCode").isEqualTo("INVALID_AMOUNT");
    }

    @Test
    @DisplayName("결제창에서 취소하면 주문이 실패로 남고, 그 뒤에는 승인할 수 없다")
    void fail_thenConfirmRejected() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);

        cardChargeService.fail(owner.getId(), p.getOrderId(), "PAY_PROCESS_CANCELED", "사용자가 결제를 취소했습니다.");

        assertThat(status(p.getOrderId())).isEqualTo(CardChargeStatus.FAILED);
        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("ALREADY_PROCESSED");
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
    }

    @Test
    @DisplayName("다시 확인할 때 결제사 기록에 이미 승인돼 있으면 승인을 또 보내지 않고 그 승인으로 충전한다")
    void confirm_resumedAlreadyApproved_usesLookup() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false));
        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        when(gateway.lookup(PAYMENT_KEY)).thenReturn(Optional.of(
                new PaymentLookup(p.getOrderId(), "DONE", AMOUNT, AMOUNT, approval(AMOUNT), List.of())));

        CardChargeDto.Result r = cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT);

        assertThat(r.getStatus()).isEqualTo(CardChargeStatus.DONE);
        verify(gateway, times(1)).confirm(anyString(), anyString(), anyLong());
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + AMOUNT);
    }

    @Test
    @DisplayName("다시 확인할 때 결제사 기록의 주문번호가 다르면 그 결제로 충전하지 않는다")
    void confirm_resumedLookupOfOtherOrder_ignored() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false));
        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        when(gateway.lookup(PAYMENT_KEY)).thenReturn(Optional.of(
                new PaymentLookup("DEP-OTHER", "DONE", AMOUNT, AMOUNT, approval(AMOUNT), List.of())));

        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");   // 결제사에 다시 물어본다 (여기서는 또 연결 실패)
        verify(gateway, times(2)).confirm(anyString(), anyString(), anyLong());
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
    }

    @Test
    @DisplayName("다시 확인할 때 결제사 기록이 중단·만료면 돈이 나가지 않은 것이라 실패로 닫는다")
    void confirm_resumedAborted_fails() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false));
        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        when(gateway.lookup(PAYMENT_KEY)).thenReturn(Optional.of(
                new PaymentLookup(p.getOrderId(), "ABORTED", AMOUNT, AMOUNT, approval(AMOUNT), List.of())));

        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("CARD_PAYMENT_FAILED");
        assertThat(status(p.getOrderId())).isEqualTo(CardChargeStatus.FAILED);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
    }

    @Test
    @DisplayName("승인 뒤 예치금 반영도 결제 취소도 실패하면 CANCEL_FAILED로 남겨 화면이 '돈이 나갔을 수 있음'으로 안내하게 한다")
    void confirm_reflectAndCancelFail_marksCancelFailed() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        doThrow(new IllegalStateException("DB 오류"))
                .when(depositService).chargeStore(any(), anyLong(), anyLong(), anyLong(), anyLong(), any(), any());
        doThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false))
                .when(gateway).cancel(anyString(), anyString(), isNull(), anyString());

        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, p.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("CARD_CHARGE_REFLECT_FAILED");
        assertThat(cardChargeService.get(owner.getId(), p.getOrderId()).getFailCode()).isEqualTo("CANCEL_FAILED");
    }

    @Autowired private CardChargeExpireScheduler expireScheduler;

    @Test
    @DisplayName("결제창만 열고 닫은 주문은 하루가 지나면 실패(EXPIRED)로 닫고, 승인 중인 주문은 건드리지 않는다")
    void expireAbandonedReady() {
        CardChargeDto.Prepared abandoned = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        CardChargeDto.Prepared confirming = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        when(gateway.confirm(anyString(), anyString(), anyLong()))
                .thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false));
        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, confirming.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");

        expireScheduler.expireBefore(LocalDateTime.now().plusMinutes(1));   // 방금 만든 주문도 "오래된 것"으로 본다

        assertThat(status(abandoned.getOrderId())).isEqualTo(CardChargeStatus.FAILED);
        assertThat(cardChargeService.get(owner.getId(), abandoned.getOrderId()).getFailCode()).isEqualTo("EXPIRED");
        assertThat(status(confirming.getOrderId())).as("돈이 나갔을 수 있어 닫지 않는다").isEqualTo(CardChargeStatus.CONFIRMING);
        // 닫힌 주문으로 돌아와도 승인하지 않는다
        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), "pay_late", abandoned.getOrderId(), AMOUNT))
                .extracting("resultCode").isEqualTo("ALREADY_PROCESSED");
    }

    @Test
    @DisplayName("하루가 안 된 결제 대기 주문은 닫지 않는다")
    void expireKeepsRecentReady() {
        CardChargeDto.Prepared p = cardChargeService.prepare(owner.getId(), AMOUNT, null);
        expireScheduler.expireBefore(LocalDateTime.now().minusHours(CardChargeExpireScheduler.EXPIRE_HOURS));
        assertThat(status(p.getOrderId())).isEqualTo(CardChargeStatus.READY);
    }

    // ── '승인 중'에 멈춘 주문 자동 마무리 ──────────────────────────

    @Autowired private CardChargeReconcileScheduler reconcileScheduler;

    @Test
    @DisplayName("승인 중에 멈춘 주문이 결제사에서 승인돼 있으면 예치금에 한 번만 더하고, 승인을 새로 보내지 않는다")
    void reconcile_approved_chargesOnce() {
        String orderId = stuckOrder(PAYMENT_KEY);
        record(PAYMENT_KEY, orderId, "DONE", AMOUNT, AMOUNT);

        assertThat(reconcileAll()).isEqualTo(1);
        assertThat(reconcileAll()).as("이미 끝난 주문은 다시 보지 않는다").isZero();

        assertThat(status(orderId)).isEqualTo(CardChargeStatus.DONE);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + AMOUNT);
        assertThat(histories()).hasSize(1);
        verify(gateway, times(1)).confirm(anyString(), anyString(), anyLong());   // 점주가 처음 보낸 것뿐
    }

    @Test
    @DisplayName("자동 마무리와 점주의 다시 확인이 겹쳐도 한 번만 충전된다")
    void reconcile_withOwnerRetry_chargesOnce() throws Exception {
        String orderId = stuckOrder(PAYMENT_KEY);
        PaymentLookup done = new PaymentLookup(orderId, "DONE", AMOUNT, AMOUNT, approval(AMOUNT), List.of());
        CyclicBarrier bothLookedUp = new CyclicBarrier(2);   // 둘 다 "승인됨"을 읽은 뒤에 충전으로 넘어가게 한다
        when(gateway.lookup(PAYMENT_KEY)).thenAnswer(inv -> {
            bothLookedUp.await(20, TimeUnit.SECONDS);
            return Optional.of(done);
        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<Integer> auto = pool.submit(this::reconcileAll);
        Future<CardChargeDto.Result> retry =
                pool.submit(() -> cardChargeService.confirm(owner.getId(), PAYMENT_KEY, orderId, AMOUNT));
        pool.shutdown();

        assertThat(auto.get(30, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(retry.get(30, TimeUnit.SECONDS).getStatus()).isEqualTo(CardChargeStatus.DONE);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + AMOUNT);
        assertThat(histories()).hasSize(1);
    }

    @Test
    @DisplayName("결제사 기록이 만료나 전액 취소면 실패로 닫고 예치금은 그대로다")
    void reconcile_expiredOrCanceled_fails() {
        String expired = stuckOrder("pay_expired");
        String canceled = stuckOrder("pay_canceled");
        record("pay_expired", expired, "EXPIRED", AMOUNT, AMOUNT);
        record("pay_canceled", canceled, "CANCELED", AMOUNT, 0);

        assertThat(reconcileAll()).isEqualTo(2);

        assertThat(status(expired)).isEqualTo(CardChargeStatus.FAILED);
        assertThat(status(canceled)).isEqualTo(CardChargeStatus.FAILED);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
    }

    @Test
    @DisplayName("금액이나 주문번호가 다르거나 아직 진행 중이면 충전도 실패 처리도 하지 않는다")
    void reconcile_unclear_keepsConfirming() {
        String amountDiffers = stuckOrder("pay_amount");
        String otherOrder = stuckOrder("pay_other");
        String inProgress = stuckOrder("pay_progress");
        record("pay_amount", amountDiffers, "DONE", AMOUNT + 1, AMOUNT + 1);
        record("pay_other", "DEP-OTHER", "DONE", AMOUNT, AMOUNT);
        record("pay_progress", inProgress, "IN_PROGRESS", AMOUNT, AMOUNT);

        assertThat(reconcileAll()).isZero();

        assertThat(List.of(status(amountDiffers), status(otherOrder), status(inProgress)))
                .containsOnly(CardChargeStatus.CONFIRMING);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE);
    }

    @Test
    @DisplayName("한 건의 조회나 충전이 실패해도 나머지는 마무리하고, 실패한 건은 다음 차례에 끝낸다")
    void reconcile_oneFails_othersContinue() {
        String lookupFails = stuckOrder("pay_down");
        String chargeFails = stuckOrder("pay_db");
        String fine = stuckOrder("pay_ok");
        when(gateway.lookup("pay_down")).thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false));
        record("pay_db", chargeFails, "DONE", AMOUNT, AMOUNT);
        record("pay_ok", fine, "DONE", AMOUNT, AMOUNT);
        doThrow(new IllegalStateException("DB 오류")).doCallRealMethod()
                .when(depositService).chargeStore(any(), anyLong(), anyLong(), anyLong(), anyLong(), any(), any());

        assertThat(reconcileAll()).isEqualTo(1);
        assertThat(status(lookupFails)).isEqualTo(CardChargeStatus.CONFIRMING);
        assertThat(status(chargeFails)).as("완료 표시도 함께 되돌아간다").isEqualTo(CardChargeStatus.CONFIRMING);
        assertThat(status(fine)).isEqualTo(CardChargeStatus.DONE);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + AMOUNT);

        assertThat(reconcileAll()).as("다음 차례에 충전이 실패했던 건을 끝낸다").isEqualTo(1);
        assertThat(status(chargeFails)).isEqualTo(CardChargeStatus.DONE);
        assertThat(balance()).isEqualTo(INITIAL_BALANCE + AMOUNT * 2);
    }

    @Test
    @DisplayName("방금 승인을 시작한 주문은 아직 처리 중일 수 있어 조회하지 않는다")
    void reconcile_recent_untouched() {
        String orderId = stuckOrder(PAYMENT_KEY);

        reconcileScheduler.reconcileStuck();

        assertThat(status(orderId)).isEqualTo(CardChargeStatus.CONFIRMING);
        verify(gateway, never()).lookup(PAYMENT_KEY);
    }

    @Test
    @DisplayName("결제사가 연달아 응답하지 않으면 이번 차례는 멈춘다")
    void reconcile_gatewayDown_stops() {
        for (int i = 0; i < CardChargeReconcileScheduler.MAX_FAILURES_IN_A_ROW + 1; i++) {
            stuckOrder("pay_down_" + i);
        }
        when(gateway.lookup(anyString())).thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false));

        assertThat(reconcileAll()).isZero();

        verify(gateway, times(CardChargeReconcileScheduler.MAX_FAILURES_IN_A_ROW)).lookup(anyString());
    }

    /** 결제사 응답을 받지 못해 '승인 중'에 멈춘 주문을 만든다 */
    private String stuckOrder(String paymentKey) {
        String orderId = cardChargeService.prepare(owner.getId(), AMOUNT, null).getOrderId();
        when(gateway.confirm(eq(paymentKey), anyString(), anyLong()))
                .thenThrow(new PaymentGatewayException("NETWORK_ERROR", "연결 실패", false));
        assertThatThrownBy(() -> cardChargeService.confirm(owner.getId(), paymentKey, orderId, AMOUNT))
                .extracting("resultCode").isEqualTo("PAYMENT_GATEWAY_ERROR");
        return orderId;
    }

    /** 결제사에 남은 결제 기록 */
    private void record(String paymentKey, String orderId, String status, long total, long balance) {
        when(gateway.lookup(paymentKey)).thenReturn(Optional.of(
                new PaymentLookup(orderId, status, total, balance, approval(total), List.of())));
    }

    /** 방금 멈춘 주문도 "오래된 것"으로 본다 */
    private int reconcileAll() {
        return reconcileScheduler.reconcileBefore(LocalDateTime.now().plusMinutes(1));
    }

    private static PaymentApproval approval(long amount) {
        return new PaymentApproval(amount, "카드", "4330********123*", LocalDateTime.now(), null);
    }

    private long balance() {
        return tx.execute(s -> depositAccountRepository.findById(account.getId()).orElseThrow().getBalance());
    }

    private CardChargeStatus status(String orderId) {
        return tx.execute(s -> cardChargeRepository.findByOrderId(orderId).map(CardCharge::getStatus).orElseThrow());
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
