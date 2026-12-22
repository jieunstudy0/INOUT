package com.jstudy.inout.payment.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.payment.dto.CardChargeDto;
import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.gateway.PaymentApproval;
import com.jstudy.inout.payment.gateway.PaymentGateway;
import com.jstudy.inout.payment.gateway.PaymentGatewayException;
import com.jstudy.inout.payment.gateway.PaymentLookup;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Optional;

/**
 * 점주 예치금 카드 충전 (토스페이먼츠). 카드 충전은 돈이 먼저 들어오므로 본사 승인 없이 바로 예치금에 더한다.
 *
 * <pre>
 * 1. prepare  : 주문번호·금액을 먼저 저장한다 (READY)
 * 2. (화면)    : 결제창에서 카드 인증 → 성공 주소로 paymentKey·orderId·amount가 돌아온다
 * 3. confirm  : 저장한 금액과 같은지 확인(CONFIRMING) → 결제사 승인 → 예치금에 더하기(DONE)
 *               결제사 호출은 DB 트랜잭션 밖에서 한다. 승인 뒤 예치금 반영이 실패하면 결제를 취소한다.
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CardChargeService {

    /** 카드 한 번에 충전할 수 있는 금액 */
    static final long MIN_AMOUNT = 1_000L;
    static final long MAX_AMOUNT = 10_000_000L;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final CardChargeRepository cardChargeRepository;
    private final DepositAccountRepository depositAccountRepository;
    private final UserRepository userRepository;
    private final DepositChargeLinkGuard linkGuard;
    private final CardChargeTxService tx;
    private final PaymentGateway gateway;

    @Transactional
    public CardChargeDto.Prepared prepare(Long ownerId, Long amount, Long changeRequestId) {
        if (amount == null || amount < MIN_AMOUNT || amount > MAX_AMOUNT) {
            throw new InoutException(ErrorCode.INVALID_AMOUNT,
                    "카드 충전은 " + String.format("%,d", MIN_AMOUNT) + "원 이상 " + String.format("%,d", MAX_AMOUNT) + "원 이하로 할 수 있습니다.");
        }
        User owner = loadOwner(ownerId);
        String clientKey = gateway.clientKey();   // 결제가 설정되지 않은 환경이면 여기서 막힌다
        if (changeRequestId != null) {
            linkGuard.requireFree(ownerId, changeRequestId);
        }
        CardCharge charge = cardChargeRepository.save(CardCharge.builder()
                .orderId(newOrderId())
                .store(owner.getStore())
                .user(owner)
                .amount(amount)
                .changeRequestId(changeRequestId)
                .build());
        return CardChargeDto.Prepared.builder()
                .orderId(charge.getOrderId())
                .amount(charge.getAmount())
                .orderName("인아웃 예치금 충전 " + String.format("%,d", amount) + "원")
                .customerName(owner.getStore().getName())
                .clientKey(clientKey)
                .build();
    }

    /**
     * 결제창에서 돌아온 결제를 승인하고 예치금에 더한다.
     * 트랜잭션을 걸지 않는다: 결제사 호출 동안 DB 연결과 잠금을 잡고 있지 않게 단계마다 {@link CardChargeTxService}를 부른다.
     */
    public CardChargeDto.Result confirm(Long ownerId, String paymentKey, String orderId, Long amount) {
        if (!StringUtils.hasText(paymentKey) || !StringUtils.hasText(orderId)) {
            throw new InoutException(ErrorCode.VALIDATION_ERROR, "결제 정보가 없습니다. 충전 창에서 다시 시작해 주세요.");
        }
        User owner = loadOwner(ownerId);
        CardChargeTxService.Begin begin = tx.begin(owner, orderId, paymentKey, amount);
        if (begin.done()) {
            return result(ownerId, orderId);
        }

        PaymentApproval approval = begin.resumed() ? alreadyApproved(orderId, paymentKey) : null;
        try {
            if (approval == null) {
                approval = gateway.confirm(paymentKey, orderId, begin.amount());
            }
        } catch (PaymentGatewayException e) {
            if (e.isDeclined()) {
                // 결제사가 거절했다 — 돈이 빠져나가지 않았다
                tx.fail(orderId, e.getCode(), e.getMessage());
                throw new InoutException(ErrorCode.CARD_PAYMENT_FAILED, e.getMessage());   // 카드사가 알려 준 사유 (예: 카드 한도가 부족합니다.)
            }
            // 결과를 알 수 없다 — '승인 중'으로 두고 다시 확인하게 한다 (같은 주문번호로 다시 승인해도 한 번만 승인된다)
            log.warn("[카드 결제] 승인 결과를 받지 못함: orderId={}, code={}", orderId, e.getCode());
            throw new InoutException(ErrorCode.PAYMENT_GATEWAY_ERROR);
        }

        if (approval.totalAmount() != begin.amount()) {
            cancelQuietly(orderId, paymentKey, "승인 금액이 주문 금액과 다름");
            tx.fail(orderId, "AMOUNT_MISMATCH", "승인 금액이 주문 금액과 달라 결제를 취소했습니다.");
            throw new InoutException(ErrorCode.CARD_PAYMENT_AMOUNT_MISMATCH);
        }

        try {
            tx.complete(orderId, approval);
        } catch (RuntimeException e) {
            // 카드에서는 돈이 나갔는데 예치금에 더하지 못했다 — 결제를 취소해 되돌린다
            log.error("[카드 결제] 승인 뒤 예치금 반영 실패 → 결제 취소: orderId={}", orderId, e);
            boolean cancelled = cancelQuietly(orderId, paymentKey, "예치금 반영 실패");
            tx.fail(orderId, cancelled ? "CHARGE_FAILED" : "CANCEL_FAILED",
                    cancelled ? "예치금에 더하지 못해 결제를 취소했습니다." : "예치금에 더하지 못했고 결제 취소도 실패했습니다. 본사 확인이 필요합니다.");
            throw new InoutException(ErrorCode.CARD_CHARGE_REFLECT_FAILED, e);
        }
        return result(ownerId, orderId);
    }

    /**
     * '승인 중'을 다시 확인할 때, 결제사 기록에 이미 승인된 결제가 있으면 그 승인을 쓴다 (다시 승인 요청하지 않는다).
     * 멱등성 키는 15일만 유효하다. 그 뒤에 승인을 다시 보내면 "이미 처리된 결제"로 돌아와 결과를 알 수 없게 된다.
     * 돈이 빠져나가지 않고 끝난 결제(중단·만료)면 실패로 닫는다. 그 밖이거나 조회할 수 없으면 null — 평소처럼 승인을 보낸다.
     */
    private PaymentApproval alreadyApproved(String orderId, String paymentKey) {
        Optional<PaymentLookup> found;
        try {
            found = gateway.lookup(paymentKey);
        } catch (PaymentGatewayException e) {
            log.warn("[카드 결제] 결제 조회 실패, 승인을 다시 보냄: orderId={}, code={}", orderId, e.getCode());
            return null;
        }
        if (found.isEmpty()) {
            return null;
        }
        PaymentLookup p = found.get();
        if (!orderId.equals(p.orderId())) {
            // 다른 주문의 결제 키 — 이 주문의 승인으로 쓰지 않는다 (승인을 보내면 결제사가 주문번호가 다르다고 거절한다)
            return null;
        }
        if (p.approved()) {
            return p.approval();
        }
        if (p.neverPaid()) {
            tx.fail(orderId, "PAYMENT_" + p.status(), "결제가 끝나지 않았습니다. 카드에서 돈은 빠져나가지 않았습니다.");
            throw new InoutException(ErrorCode.CARD_PAYMENT_FAILED);
        }
        return null;
    }

    /** 결제창에서 취소·실패로 돌아왔을 때 */
    public void fail(Long ownerId, String orderId, String code, String message) {
        tx.failBeforeConfirm(loadOwner(ownerId), orderId,
                StringUtils.hasText(code) ? code : "USER_CANCEL",
                StringUtils.hasText(message) ? message : "결제창에서 결제를 취소했습니다.");
    }

    /** 결과 화면을 새로고침하거나 다시 열었을 때 */
    @Transactional(readOnly = true)
    public CardChargeDto.Result get(Long ownerId, String orderId) {
        return result(ownerId, orderId);
    }

    private CardChargeDto.Result result(Long ownerId, String orderId) {
        User owner = loadOwner(ownerId);
        CardCharge charge = cardChargeRepository.findByOrderId(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CHARGE_NOT_FOUND));
        CardChargeTxService.requireSameStore(owner, charge);
        Long balance = depositAccountRepository.findByStoreId(owner.getStore().getId())
                .map(DepositAccount::getBalance).orElse(0L);
        return CardChargeDto.Result.of(charge, balance);
    }

    private boolean cancelQuietly(String orderId, String paymentKey, String reason) {
        try {
            gateway.cancel(paymentKey, reason, null, "cancel-" + paymentKey);
            return true;
        } catch (RuntimeException e) {
            log.error("[카드 결제] 결제 취소 실패 — 본사 확인 필요: orderId={}", orderId, e);
            return false;
        }
    }

    private User loadOwner(Long ownerId) {
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        if (owner.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }
        return owner;
    }

    /** DEP-20261208-3F9A1C0B7E21 (날짜 + 무작위 12자리) */
    private static String newOrderId() {
        byte[] bytes = new byte[6];
        RANDOM.nextBytes(bytes);
        return "DEP-" + LocalDate.now().format(DAY) + "-" + HexFormat.of().withUpperCase().formatHex(bytes);
    }
}
