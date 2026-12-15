package com.jstudy.inout.payment.service;

import com.jstudy.inout.payment.entity.DepositSource;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.CardChargeStatus;
import com.jstudy.inout.payment.gateway.PaymentApproval;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.request.service.ChangeRequestService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 카드 충전의 DB 단계들. 결제사 호출(최대 60초)을 DB 트랜잭션 밖에 두려고
 * {@link CardChargeService}가 "승인 시작 → 결제사 승인 → 충전 완료"를 이 클래스의 트랜잭션 메서드로 나눠 부른다.
 */
@Service
@RequiredArgsConstructor
public class CardChargeTxService {

    private final CardChargeRepository cardChargeRepository;
    private final DepositService depositService;
    private final ChangeRequestService changeRequestService;
    private final DepositChargeLinkGuard linkGuard;

    /**
     * 승인 시작 결과: 이미 끝난 주문이면 done=true (성공 화면을 새로고침한 경우).
     * resumed=true면 '승인 중'을 다시 확인하는 것 — 앞선 승인이 결제사에서는 이미 됐을 수 있다.
     */
    public record Begin(boolean done, boolean resumed, long amount) {
    }

    /**
     * 주문을 잠그고, 같은 매장·같은 금액인지 확인한 뒤 '승인 중'으로 바꾼다.
     * 같은 결제 키로 다시 오면(새로고침·재시도) 그대로 이어서 승인한다 — 결제사도 주문번호 멱등성 키로 한 번만 승인한다.
     */
    @Transactional
    public Begin begin(User owner, String orderId, String paymentKey, Long amount) {
        CardCharge charge = lock(orderId);
        requireSameStore(owner, charge);
        if (charge.getStatus() == CardChargeStatus.DONE && paymentKey.equals(charge.getPaymentKey())) {
            return new Begin(true, false, charge.getAmount());
        }
        if (charge.getStatus() == CardChargeStatus.CONFIRMING && paymentKey.equals(charge.getPaymentKey())) {
            return new Begin(false, true, charge.getAmount());
        }
        if (charge.getStatus() != CardChargeStatus.READY) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED);
        }
        // 결제창 주소의 금액은 사용자가 바꿀 수 있다. 서버에 저장한 금액과 다르면 승인하지 않는다
        if (amount == null || amount.longValue() != charge.getAmount()) {
            throw new InoutException(ErrorCode.CARD_PAYMENT_AMOUNT_MISMATCH);
        }
        // 직원 요청에 연결된 주문이면, 결제창을 연 사이 같은 요청에 다른 충전이 연결됐는지 승인 전에 다시 본다 (돈은 아직 안 나갔다)
        if (charge.getChangeRequestId() != null) {
            linkGuard.lockAndRequireFree(owner.getId(), charge.getChangeRequestId(), charge.getId());
        }
        charge.startConfirm(paymentKey);
        return new Begin(false, false, charge.getAmount());
    }

    /**
     * 결제사가 승인한 주문을 완료하고 예치금에 더한다. 직원 요청에서 시작했으면 그 요청도 '충전 완료'로 닫는다.
     * 이미 완료됐으면(동시에 두 번 승인 응답이 온 경우) 아무것도 하지 않는다 — 두 번 충전되지 않는다.
     */
    @Transactional
    public void complete(String orderId, PaymentApproval approval) {
        CardCharge charge = lock(orderId);
        if (charge.getStatus() == CardChargeStatus.DONE) {
            return;
        }
        charge.complete(approval.method(), approval.cardNumber(), approval.approvedAt(), approval.receiptUrl());

        Long ownerId = charge.getUser().getId();
        Long requestedBy = charge.getChangeRequestId() == null ? ownerId
                : changeRequestService.findRequesterId(charge.getChangeRequestId()).orElse(ownerId);
        // 결제한 매장에 넣는다 (그 사이 점주 소속이 바뀌어도 돈을 낸 매장으로)
        depositService.chargeStore(charge.getStore(), ownerId, ownerId, requestedBy, charge.getAmount(),
                "카드 충전 (주문번호 " + charge.getOrderId() + ")", DepositSource.cardCharge(charge.getId()));

        if (charge.getChangeRequestId() != null) {
            changeRequestService.closeDepositCharge(charge.getChangeRequestId(), ownerId, true,
                    "점주가 카드로 " + String.format("%,d", charge.getAmount()) + "원을 충전했습니다. 매장 예치금에 반영되었습니다.");
        }
    }

    /** 결제하지 못한 주문. 이미 충전이 끝난 주문은 건드리지 않는다 */
    @Transactional
    public void fail(String orderId, String code, String message) {
        CardCharge charge = lock(orderId);
        if (charge.getStatus() != CardChargeStatus.DONE) {
            charge.fail(code, message);
        }
    }

    /** 점주가 결제창에서 취소했거나 결제창이 실패로 돌려보냈을 때. 결제 대기 중인 주문만 실패로 바꾼다 */
    @Transactional
    public void failBeforeConfirm(User owner, String orderId, String code, String message) {
        CardCharge charge = lock(orderId);
        requireSameStore(owner, charge);
        if (charge.getStatus() == CardChargeStatus.READY) {
            charge.fail(code, message);
        }
    }

    private CardCharge lock(String orderId) {
        Long id = cardChargeRepository.findIdByOrderId(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CHARGE_NOT_FOUND));
        return cardChargeRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CHARGE_NOT_FOUND));
    }

    static void requireSameStore(User owner, CardCharge charge) {
        if (owner.getStore() == null || !owner.getStore().getId().equals(charge.getStore().getId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        }
    }
}
