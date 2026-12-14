package com.jstudy.inout.payment.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.payment.dto.CardCancelDto;
import com.jstudy.inout.payment.entity.CardCancelStatus;
import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.CardChargeCancel;
import com.jstudy.inout.payment.entity.CardChargeStatus;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.gateway.PaymentCancelResult;
import com.jstudy.inout.payment.gateway.PaymentGateway;
import com.jstudy.inout.payment.gateway.PaymentGatewayException;
import com.jstudy.inout.payment.gateway.PaymentLookup;
import com.jstudy.inout.payment.repository.CardChargeCancelRepository;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 카드 충전 취소(환불). 점주가 요청하고 본사가 승인하면 예치금을 먼저 줄인 뒤 원래 카드 결제를 그 금액만큼 취소한다.
 *
 * <pre>
 * 규칙
 * - 카드로 낸 돈은 원래 카드로만 돌려준다 (계좌 환불은 없다 — 카드로 현금을 만드는 길이 된다)
 * - 한 번에 취소할 수 있는 금액: 그 결제에서 아직 취소하지 않은 금액, 그리고 지금 예치금 잔액 안
 * - 한 결제에 끝나지 않은 취소 요청은 하나만
 * 승인 순서
 * 1. begin  : 예치금을 먼저 줄인다 (잔액이 모자라면 여기서 멈춤) → '취소 중'
 * 2. 결제사 : 그 금액만 일부 취소 (트랜잭션 밖. 요청 번호로 만든 멱등성 키라 다시 눌러도 한 번만 취소)
 * 3. finish : '완료' + 결제 건의 취소 금액 늘리기 / 거절이면 revert: 줄였던 예치금을 되돌리고 '실패'
 *    결과를 모르면 '취소 중'으로 두고 본사가 다시 승인하게 한다
 * 돈이 어긋나지 않게
 * - 거절 응답이어도, '취소 중'을 다시 눌렀을 때도 결제사 결제 조회로 실제 취소 여부를 먼저 본다 (check)
 * - 다른 승인이 결제사 응답을 기다리는 중이면 같은 취소를 또 보내지 않는다 (CARD_CANCEL_IN_PROGRESS)
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CardCancelService {

    private static final Set<CardCancelStatus> ACTIVE = EnumSet.of(CardCancelStatus.REQUESTED, CardCancelStatus.CANCELLING);
    private static final int REASON_MAX = 300;

    private final CardChargeRepository cardChargeRepository;
    private final CardChargeCancelRepository cancelRepository;
    private final DepositAccountRepository depositAccountRepository;
    private final UserRepository userRepository;
    private final CardCancelTxService tx;
    private final PaymentGateway gateway;
    private final Notifier notifier;
    private final DepositHistoryRepository depositHistoryRepository;

    /** 점주 화면: 우리 매장의 카드 충전(최근 50건)과 각각의 취소 요청 */
    @Transactional(readOnly = true)
    public List<CardCancelDto.ChargeItem> ownerCharges(Long ownerId) {
        User owner = loadOwner(ownerId);
        List<CardCharge> charges = cardChargeRepository.findTop50ByStoreIdAndStatusOrderByIdDesc(
                owner.getStore().getId(), CardChargeStatus.DONE);
        if (charges.isEmpty()) return List.of();
        Map<Long, List<CardCancelDto.Item>> cancels = cancelRepository
                .findByCardChargeIdInOrderByIdDesc(charges.stream().map(CardCharge::getId).toList()).stream()
                .collect(Collectors.groupingBy(c -> c.getCardCharge().getId(),
                        Collectors.mapping(c -> CardCancelDto.Item.of(c, null), Collectors.toList())));
        return charges.stream()
                .map(c -> CardCancelDto.ChargeItem.of(c, cancels.getOrDefault(c.getId(), List.of())))
                .toList();
    }

    /** 점주가 카드 충전 취소를 요청한다. 돈은 아직 움직이지 않는다 (본사가 승인할 때 움직인다) */
    @Transactional
    public CardCancelDto.Item request(Long ownerId, String orderId, Long amount, String reason) {
        User owner = loadOwner(ownerId);
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new InoutException(ErrorCode.CARD_CANCEL_REASON_REQUIRED);
        }
        if (trimmed.length() > REASON_MAX) {
            throw new InoutException(ErrorCode.VALIDATION_ERROR, "취소 사유는 " + REASON_MAX + "자까지 쓸 수 있습니다.");
        }

        // 결제 건을 잠근다: 같은 결제에 취소 요청이 동시에 두 개 생기지 않게 (번호를 먼저 찾고 기본 키로 잠금 — TROUBLESHOOTING 2.6)
        Long chargeId = cardChargeRepository.findIdByOrderId(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CHARGE_NOT_FOUND));
        CardCharge charge = cardChargeRepository.findByIdForUpdate(chargeId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CHARGE_NOT_FOUND));
        CardChargeTxService.requireSameStore(owner, charge);
        if (charge.getStatus() != CardChargeStatus.DONE) {
            throw new InoutException(ErrorCode.CARD_CANCEL_AMOUNT_INVALID, "충전이 끝난 카드 결제만 취소할 수 있습니다.");
        }
        long cancellable = charge.cancellableAmount();
        if (amount == null || amount < 1 || amount > cancellable) {
            throw new InoutException(ErrorCode.CARD_CANCEL_AMOUNT_INVALID,
                    "이 결제에서 취소할 수 있는 금액은 " + String.format("%,d", cancellable) + "원까지입니다.");
        }
        if (!cancelRepository.findActiveForUpdate(chargeId, ACTIVE).isEmpty()) {
            throw new InoutException(ErrorCode.CARD_CANCEL_ALREADY_REQUESTED);
        }
        long balance = currentBalance(owner.getStore().getId());
        if (amount > balance) {
            // 본사 승인 때 다시 확인한다. 여기서는 안 될 요청을 미리 막아 준다
            throw new InoutException(ErrorCode.INSUFFICIENT_BALANCE,
                    "지금 예치금(" + String.format("%,d", balance) + "원)보다 많이 취소할 수 없습니다. 이미 쓴 돈은 카드로 돌려받을 수 없습니다.");
        }

        CardChargeCancel saved = cancelRepository.save(CardChargeCancel.builder()
                .cardCharge(charge)
                .requester(owner)
                .amount(amount)
                .reason(trimmed)
                .build());
        notifier.send(NotificationType.CARD_CANCEL_REQUESTED,
                owner.getStore().getName() + " 카드 충전 취소 요청이 들어왔습니다",
                String.format("%,d", amount) + "원 · 사유: " + trimmed, ownerId,
                Target.admins("/admin/deposit/card-cancels"));
        return CardCancelDto.Item.of(saved, null);
    }

    /** 점주가 본사 승인 전에 요청을 거둔다 */
    @Transactional
    public void withdraw(Long ownerId, Long cancelId) {
        User owner = loadOwner(ownerId);
        CardChargeCancel cancel = cancelRepository.findByIdForUpdate(cancelId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CANCEL_NOT_FOUND));
        if (!owner.getStore().getId().equals(cancel.getStore().getId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        }
        if (cancel.getStatus() != CardCancelStatus.REQUESTED) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED);
        }
        cancel.withdraw();
    }

    /** 본사 목록. status가 비어 있으면 전부 */
    @Transactional(readOnly = true)
    public CardCancelDto.AdminList adminList(CardCancelStatus status, int page, int size) {
        Set<CardCancelStatus> statuses = status == null ? EnumSet.allOf(CardCancelStatus.class) : EnumSet.of(status);
        var items = cancelRepository.findByStatusInOrderByIdDesc(statuses, PageRequest.of(page, Math.min(Math.max(size, 1), 50)))
                .map(c -> CardCancelDto.Item.of(c, currentBalance(c.getStore().getId())));
        return CardCancelDto.AdminList.builder()
                .requestedCount(cancelRepository.countByStatus(CardCancelStatus.REQUESTED))
                .cancellingCount(cancelRepository.countByStatus(CardCancelStatus.CANCELLING))
                .items(items)
                .build();
    }

    /** 본사 상세: 요청 내용, 예치금이 빠지고 되돌려진 기록, 결제사 취소 시도, 같은 결제의 다른 요청 */
    @Transactional(readOnly = true)
    public CardCancelDto.Detail adminDetail(Long cancelId) {
        CardChargeCancel c = cancelRepository.findById(cancelId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CANCEL_NOT_FOUND));
        CardCharge charge = c.getCardCharge();
        List<CardCancelDto.Item> others = cancelRepository.findByCardChargeIdInOrderByIdDesc(List.of(charge.getId())).stream()
                .filter(o -> !o.getId().equals(cancelId))
                .map(o -> CardCancelDto.Item.of(o, null))
                .toList();
        return CardCancelDto.Detail.builder()
                .item(CardCancelDto.Item.of(c, currentBalance(c.getStore().getId())))
                .receiptUrl(charge.getReceiptUrl())
                .cancelApprovedAt(c.getApprovedAt())
                .deducted(CardCancelDto.DepositStep.of(history(c.getDeductHistoryId())))
                .gatewayAttempts(c.getGatewayAttempts())
                .lastAttemptAt(c.getLastAttemptAt())
                .lastAttemptError(c.getLastAttemptError())
                .canceledAt(c.getCanceledAt())
                .transactionKey(c.getTransactionKey())
                .failCode(c.getFailCode())
                .reverted(CardCancelDto.DepositStep.of(history(c.getRevertHistoryId())))
                .others(others)
                .build();
    }

    private DepositHistory history(Long id) {
        return id == null ? null : depositHistoryRepository.findById(id).orElse(null);
    }

    /**
     * 본사 승인: 예치금을 줄이고 카드 결제를 그 금액만큼 취소한다.
     * 트랜잭션을 걸지 않는다: 결제사 호출 동안 DB 잠금을 잡고 있지 않게 단계마다 {@link CardCancelTxService}를 부른다.
     */
    public CardCancelDto.Item approve(Long adminId, Long cancelId) {
        CardCancelTxService.Begin begin = tx.begin(adminId, cancelId);
        if (begin.done()) {
            return tx.item(cancelId);
        }
        if (begin.resumed()) {
            // 앞서 보낸 취소가 결제사에서는 이미 됐을 수 있다 — 기록을 먼저 보고, 됐으면 다시 보내지 않는다
            // (멱등성 키는 15일만 유효하다. 그 뒤에 같은 취소를 또 보내면 한 번 더 취소될 수 있다)
            Check check = check(begin);
            if (check.verdict() == Verdict.APPLIED) {
                tx.finish(cancelId, check.result());
                return tx.item(cancelId);
            }
            if (check.verdict() == Verdict.UNCLEAR) {
                throw unknown(cancelId, check.note());
            }
        }

        PaymentCancelResult result;
        try {
            result = gateway.cancel(begin.paymentKey(), cancelReason(begin.reason()), begin.amount(), "card-cancel-" + cancelId);
        } catch (PaymentGatewayException e) {
            if (!e.isDeclined()) {
                // 결과를 모른다 — '취소 중'으로 두고 다시 누르게 한다. 같은 멱등성 키라 두 번 취소되지 않는다
                log.warn("[카드 취소] 결제사 응답을 받지 못함: cancelId={}, code={}", cancelId, e.getCode());
                throw unknown(cancelId, "[" + e.getCode() + "] " + e.getMessage());
            }
            // 거절 응답이어도 예치금을 되돌리기 전에 결제사 기록으로 한 번 더 확인한다.
            // 실제로 취소됐는데 되돌리면 매장이 카드와 예치금으로 두 번 돌려받는다
            Check check = check(begin);
            if (check.verdict() == Verdict.APPLIED) {
                log.warn("[카드 취소] 거절 응답이었지만 결제사 기록상 취소됨: cancelId={}, code={}", cancelId, e.getCode());
                tx.finish(cancelId, check.result());
                return tx.item(cancelId);
            }
            if (check.verdict() == Verdict.UNCLEAR) {
                throw unknown(cancelId, "[" + e.getCode() + "] " + e.getMessage() + " / " + check.note());
            }
            tx.revert(cancelId, e.getCode(), e.getMessage());
            throw new InoutException(ErrorCode.CARD_CANCEL_FAILED,
                    "결제사가 취소를 거절했습니다: " + e.getMessage() + " 줄였던 예치금은 되돌렸습니다.");
        }
        tx.finish(cancelId, result);
        return tx.item(cancelId);   // approve에는 트랜잭션이 없으므로 결과는 트랜잭션 클래스에서 만든다 (같은 클래스 메서드를 부르면 트랜잭션이 열리지 않는다)
    }

    /** 결제사 기록으로 본 이 취소의 결과 */
    enum Verdict {
        /** 결제사에서 이 금액만큼 취소됐다 */
        APPLIED,
        /** 결제사 남은 금액이 그대로다 — 취소되지 않았다 */
        NOT_APPLIED,
        /** 이 결제사는 조회할 수 없다 (가짜 결제가 모르는 결제) — 응답을 그대로 믿는다 */
        NO_RECORD,
        /** 조회에 실패했거나 남은 금액이 예상과 다르다 — 사람이 확인해야 한다 */
        UNCLEAR
    }

    record Check(Verdict verdict, PaymentCancelResult result, String note) {
    }

    /**
     * 결제사에 남은 금액으로 이 취소가 됐는지 판단한다.
     * 이 취소 전 남은 금액(balanceBefore)에서 취소 금액을 뺀 값이면 됨, 그대로면 안 됨, 둘 다 아니면 모름.
     */
    private Check check(CardCancelTxService.Begin begin) {
        Optional<PaymentLookup> found;
        try {
            found = gateway.lookup(begin.paymentKey());
        } catch (PaymentGatewayException e) {
            if (e.isDeclined()) {
                // 결제사에 그런 결제가 없다(404 등) — 취소됐을 수도 없으니 거절 응답을 그대로 믿는다
                return new Check(Verdict.NO_RECORD, null, null);
            }
            return new Check(Verdict.UNCLEAR, null, "결제 조회 실패 [" + e.getCode() + "]");
        }
        if (found.isEmpty()) {
            return new Check(Verdict.NO_RECORD, null, null);
        }
        PaymentLookup p = found.get();
        if (p.balanceAmount() == begin.balanceBefore() - begin.amount()) {
            PaymentCancelResult r = p.lastCancelOf(begin.amount());
            return new Check(Verdict.APPLIED, r, null);
        }
        if (p.balanceAmount() == begin.balanceBefore()) {
            return new Check(Verdict.NOT_APPLIED, null, null);
        }
        return new Check(Verdict.UNCLEAR, null, String.format(
                "결제사에 남은 금액 %,d원이 예상(취소 전 %,d원 / 취소 뒤 %,d원)과 달라 확인이 필요합니다",
                p.balanceAmount(), begin.balanceBefore(), begin.balanceBefore() - begin.amount()));
    }

    /** 결과를 모른다 — '취소 중'에 두고 무엇 때문인지 남긴 뒤 다시 누르게 한다 */
    private InoutException unknown(Long cancelId, String note) {
        tx.recordAttemptError(cancelId, note);
        return new InoutException(ErrorCode.PAYMENT_GATEWAY_ERROR,
                "결제사에서 취소 결과를 확인하지 못했습니다. 잠시 후 [다시 요청]을 눌러 주세요. 같은 요청은 한 번만 취소됩니다.");
    }

    /** 본사 반려 */
    @Transactional
    public void reject(Long adminId, Long cancelId, String reason) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));
        CardChargeCancel cancel = cancelRepository.findByIdForUpdate(cancelId)
                .orElseThrow(() -> new InoutException(ErrorCode.CARD_CANCEL_NOT_FOUND));
        if (cancel.getStatus() != CardCancelStatus.REQUESTED) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED);
        }
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new InoutException(ErrorCode.REJECT_REASON_REQUIRED);
        }
        cancel.reject(admin, trimmed.length() > REASON_MAX ? trimmed.substring(0, REASON_MAX) : trimmed);
        notifier.send(NotificationType.CARD_CANCEL_DECIDED, "카드 충전 취소 요청이 반려되었습니다",
                String.format("%,d", cancel.getAmount()) + "원 · 사유: " + trimmed, adminId,
                Target.user(cancel.getRequester().getId(), "/owner/deposit"));
    }

    private long currentBalance(Long storeId) {
        return depositAccountRepository.findByStoreId(storeId).map(DepositAccount::getBalance).orElse(0L);
    }

    /** 결제사에 남는 취소 사유 (토스는 200자까지) */
    private static String cancelReason(String reason) {
        String text = "점주 요청: " + (reason == null ? "" : reason);
        return text.length() > 200 ? text.substring(0, 200) : text;
    }

    private User loadOwner(Long ownerId) {
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        if (owner.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }
        return owner;
    }
}
