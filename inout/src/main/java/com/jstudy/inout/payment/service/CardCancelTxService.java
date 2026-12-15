package com.jstudy.inout.payment.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.payment.dto.CardCancelDto;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.gateway.PaymentCancelResult;
import java.time.LocalDateTime;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.entity.CardCancelStatus;
import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.CardChargeCancel;
import com.jstudy.inout.payment.repository.CardChargeCancelRepository;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 카드 충전 취소 승인의 DB 단계들. 결제사 취소 호출을 DB 트랜잭션 밖에 두려고
 * {@link CardCancelService#approve}가 "예치금 먼저 줄이기 → 결제사 취소 → 완료(또는 되돌리기)"를 이 클래스의 트랜잭션 메서드로 나눠 부른다.
 *
 * <p>예치금을 먼저 줄이는 이유: 카드 결제를 먼저 취소하면, 그 사이 매장이 예치금을 써 버려 돌려준 돈과 남은 돈이 겹칠 수 있다.
 * 잔액이 모자라면 여기서 멈추고 카드 쪽은 건드리지 않는다.</p>
 */
@Service
@RequiredArgsConstructor
public class CardCancelTxService {

    private final CardChargeCancelRepository cancelRepository;
    private final CardChargeRepository cardChargeRepository;
    private final UserRepository userRepository;
    private final DepositService depositService;
    private final Notifier notifier;
    private final DepositAccountRepository depositAccountRepository;

    /**
     * 결제사에 보낼 값. done=true면 이미 끝난 요청이라 결제사를 부르지 않는다.
     * resumed=true면 '취소 중'을 다시 누른 것 — 앞서 보낸 취소가 이미 됐을 수 있다.
     * balanceBefore: 이 취소 전에 결제사에 남아 있어야 할 금액. 결제사 기록과 맞춰 이 취소가 됐는지 판단한다.
     */
    public record Begin(boolean done, boolean resumed, String paymentKey, long amount, String reason, long balanceBefore) {
    }

    /**
     * 요청을 잠그고, 아직 취소하지 않은 금액 안인지 확인한 뒤 예치금을 먼저 줄이고 '취소 중'으로 바꾼다.
     * 이미 '취소 중'이면(결제사 응답을 못 받아 본사가 다시 누름) 예치금은 다시 줄이지 않고 그대로 이어서 취소한다.
     */
    @Transactional
    public Begin begin(Long adminId, Long cancelId) {
        CardChargeCancel cancel = lock(cancelId);
        CardCharge charge = cardChargeRepository.findByIdForUpdate(cancel.getCardCharge().getId())
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CHARGE_NOT_FOUND));
        // 한 결제에 끝나지 않은 취소는 하나뿐이고 취소 금액은 완료 때만 늘어나므로, 지금 남은 금액이 이 취소 전 금액이다
        long balanceBefore = charge.getAmount() - charge.getCancelledAmount();
        if (cancel.getStatus() == CardCancelStatus.DONE) {
            return new Begin(true, false, charge.getPaymentKey(), cancel.getAmount(), cancel.getReason(), balanceBefore);
        }
        if (cancel.getStatus() == CardCancelStatus.CANCELLING) {
            if (cancel.attemptInFlight(LocalDateTime.now())) {
                // 다른 승인이 결제사 응답을 기다리는 중 — 같은 취소를 또 보내면 결제사가 409(처리 중)로 답하고, 그것을 거절로 오해하면 돈이 어긋난다
                throw new InoutException(ErrorCode.CARD_CANCEL_IN_PROGRESS);
            }
            cancel.recordAttempt();   // 결제사 응답을 못 받아 다시 누름: 몇 번째 시도인지 남긴다
            return new Begin(false, true, charge.getPaymentKey(), cancel.getAmount(), cancel.getReason(), balanceBefore);
        }
        if (cancel.getStatus() != CardCancelStatus.REQUESTED) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED);
        }
        if (cancel.getAmount() > charge.cancellableAmount()) {
            throw new InoutException(ErrorCode.CARD_CANCEL_AMOUNT_INVALID);
        }
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));
        User requester = cancel.getRequester();
        if (requester.getStore() == null || !requester.getStore().getId().equals(cancel.getStore().getId())) {
            // 요청한 점주가 다른 매장으로 옮겼다 — 엉뚱한 매장 예치금에서 빼지 않는다
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN, "요청한 점주가 이 매장 소속이 아니어서 취소할 수 없습니다.");
        }
        DepositHistory deducted;
        try {
            deducted = depositService.deductForCardCancel(cancel.getStore(), requester.getId(), adminId, cancel.getAmount(),
                    "카드 충전 취소 (주문번호 " + charge.getOrderId() + ")", cancel.getId());
        } catch (InoutException e) {
            if (e.getCode() == ErrorCode.INSUFFICIENT_BALANCE) {
                // 이미 쓴 돈은 카드로 돌려줄 수 없다. 이 트랜잭션은 롤백되고 요청은 '요청됨' 그대로 남는다
                throw new InoutException(ErrorCode.INSUFFICIENT_BALANCE,
                        "매장 예치금이 취소 금액보다 적어 취소할 수 없습니다. 반려하고 점주에게 금액을 줄여 다시 요청하게 해 주세요.");
            }
            throw e;
        }
        cancel.startCancel(admin, deducted.getId());
        cancel.recordAttempt();
        return new Begin(false, false, charge.getPaymentKey(), cancel.getAmount(), cancel.getReason(), balanceBefore);
    }

    /** 결제사가 취소했다. 이미 끝났으면(두 번 눌러 응답이 겹침) 아무것도 하지 않는다 */
    @Transactional
    public void finish(Long cancelId, PaymentCancelResult result) {
        CardChargeCancel cancel = lock(cancelId);
        if (cancel.getStatus() == CardCancelStatus.DONE) {
            return;
        }
        CardCharge charge = cardChargeRepository.findByIdForUpdate(cancel.getCardCharge().getId())
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CHARGE_NOT_FOUND));
        cancel.complete(result != null && result.canceledAt() != null ? result.canceledAt() : LocalDateTime.now(),
                result != null ? result.transactionKey() : null);
        charge.addCancelled(cancel.getAmount());
        notifier.send(NotificationType.CARD_CANCEL_DECIDED, "카드 충전 취소가 끝났습니다",
                String.format("%,d", cancel.getAmount()) + "원을 결제한 카드로 돌려드렸습니다. 카드사에 따라 반영까지 며칠 걸릴 수 있습니다.",
                cancel.getProcessor() != null ? cancel.getProcessor().getId() : null,
                Target.user(cancel.getRequester().getId(), "/owner/deposit"));
    }

    /** 결제사가 취소를 거절했다. 먼저 줄였던 예치금을 되돌린다 */
    @Transactional
    public void revert(Long cancelId, String code, String message) {
        CardChargeCancel cancel = lock(cancelId);
        if (cancel.getStatus() != CardCancelStatus.CANCELLING) {
            return;
        }
        Long requesterId = cancel.getRequester().getId();
        Long adminId = cancel.getProcessor() != null ? cancel.getProcessor().getId() : requesterId;
        DepositHistory restored = depositService.restoreCardCancel(cancel.getStore(), requesterId, adminId, cancel.getAmount(),
                "카드 충전 취소 실패로 되돌림 (주문번호 " + cancel.getCardCharge().getOrderId() + ")", cancel.getId());
        cancel.fail(code, message, restored.getId());
        notifier.send(NotificationType.CARD_CANCEL_DECIDED, "카드 충전 취소를 하지 못했습니다",
                "결제사가 취소를 거절했습니다: " + message + " 예치금은 그대로입니다.", adminId,
                Target.user(requesterId, "/owner/deposit"));
    }

    /** 결제사 응답을 받지 못했다(연결 끊김 등). '취소 중' 그대로 두고 무슨 일이 있었는지만 남긴다 */
    @Transactional
    public void recordAttemptError(Long cancelId, String message) {
        CardChargeCancel cancel = lock(cancelId);
        if (cancel.getStatus() == CardCancelStatus.CANCELLING) {
            cancel.recordAttemptError(message);
        }
    }

    /** 처리 결과 한 건 (그 매장의 지금 잔액 포함) */
    @Transactional(readOnly = true)
    public CardCancelDto.Item item(Long cancelId) {
        CardChargeCancel cancel = cancelRepository.findById(cancelId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CANCEL_NOT_FOUND));
        Long balance = depositAccountRepository.findByStoreId(cancel.getStore().getId())
                .map(DepositAccount::getBalance).orElse(0L);
        return CardCancelDto.Item.of(cancel, balance);
    }

    private CardChargeCancel lock(Long cancelId) {
        return cancelRepository.findByIdForUpdate(cancelId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CANCEL_NOT_FOUND));
    }
}
