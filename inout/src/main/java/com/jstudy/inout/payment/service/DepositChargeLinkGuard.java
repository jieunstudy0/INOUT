package com.jstudy.inout.payment.service;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.payment.entity.CardChargeStatus;
import com.jstudy.inout.payment.entity.ChargeStatus;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.payment.repository.ChargeRequestRepository;
import com.jstudy.inout.request.service.ChangeRequestService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 직원의 예치금 충전 요청 하나에는 충전 하나만 연결한다.
 * 본사 승인을 기다리는 충전 신청이나, 결제사 승인 중·완료된 카드 충전이 이미 있으면 또 연결하지 않는다
 * (예전에는 "끝나지 않은 요청"만 확인해, 같은 요청으로 무통장 신청과 카드 충전을 둘 다 하거나 카드로 두 번 낼 수 있었다).
 * 결제창만 열고 닫은 카드 주문(결제 대기)은 연결로 치지 않는다 — 돈이 나가지 않았고, 승인을 시작할 때 다시 확인한다.
 */
@Component
@RequiredArgsConstructor
public class DepositChargeLinkGuard {

    private static final List<CardChargeStatus> CARD_IN_USE = List.of(CardChargeStatus.CONFIRMING, CardChargeStatus.DONE);

    private final ChangeRequestService changeRequestService;
    private final ChargeRequestRepository chargeRequestRepository;
    private final CardChargeRepository cardChargeRepository;

    /** 화면에 바로 알려 주기 위한 확인 (잠그지 않는다). 결제창을 열기 전에 부른다 */
    @Transactional(readOnly = true)
    public void requireFree(Long ownerId, Long changeRequestId) {
        changeRequestService.requireLinkableDepositCharge(ownerId, changeRequestId);
        requireNoOtherCharge(changeRequestId, null);
    }

    /**
     * 요청을 잠근 뒤 다른 연결이 없는지 확인한다. 돈이 움직이기 직전(충전 신청 저장, 카드 승인 시작)에 부른다.
     * 같은 요청을 연결하려는 두 처리는 이 잠금에서 줄을 서므로, 뒤에 온 쪽은 앞의 연결을 보고 막힌다.
     *
     * @param exceptCardChargeId 지금 승인을 시작하는 카드 주문 (자기 자신은 빼고 본다)
     */
    @Transactional
    public void lockAndRequireFree(Long ownerId, Long changeRequestId, Long exceptCardChargeId) {
        changeRequestService.lockLinkableDepositCharge(ownerId, changeRequestId);
        requireNoOtherCharge(changeRequestId, exceptCardChargeId);
    }

    private void requireNoOtherCharge(Long changeRequestId, Long exceptCardChargeId) {
        boolean pendingBankCharge = chargeRequestRepository.existsByChangeRequestIdAndStatus(changeRequestId, ChargeStatus.PENDING);
        boolean cardInUse = exceptCardChargeId == null
                ? cardChargeRepository.existsByChangeRequestIdAndStatusIn(changeRequestId, CARD_IN_USE)
                : cardChargeRepository.existsByChangeRequestIdAndStatusInAndIdNot(changeRequestId, CARD_IN_USE, exceptCardChargeId);
        if (pendingBankCharge || cardInUse) {
            throw new InoutException(ErrorCode.DEPOSIT_CHARGE_ALREADY_LINKED);
        }
    }
}
