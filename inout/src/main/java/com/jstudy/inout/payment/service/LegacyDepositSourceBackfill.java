package com.jstudy.inout.payment.service;

import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.entity.*;
import com.jstudy.inout.payment.repository.CardChargeCancelRepository;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.payment.repository.ChargeRequestRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 원래 건 칸(source_type, source_id)이 생기기 전 거래에 원래 건을 한 번 채운다 (DepositHistorySourceRunner가 시작할 때 부른다).
 *
 * 예전 설명 글을 읽는 코드는 이 클래스에만 있다. 아래 형식은 칸이 생기기 전(2026-12) 서버와 데모 데이터가 남긴 그대로다.
 * 지금 서버가 남기는 설명 문구를 바꿔도 이 클래스는 고치지 않는다 — 새 기록은 처음부터 칸이 채워져 이 클래스를 거치지 않는다.
 *
 * 원래 건으로 보이는 번호가 설명에 있는데 그 건을 찾지 못하면 UNKNOWN으로 둔다. "직접 지급"처럼 추측해 적지 않는다.
 */
@Service
@RequiredArgsConstructor
public class LegacyDepositSourceBackfill {

    /** "예치금 충전 요청 승인 (요청번호: 12)", 데모 "예치금 충전 승인 (요청 #12)" */
    static final Pattern CHARGE_REQUEST = Pattern.compile("요청(?:번호: | #)(\\d+)");
    /** "카드 충전 (주문번호 DEP-…)", "카드 충전 취소 (주문번호 DEP-…)" */
    static final Pattern CARD_ORDER = Pattern.compile("주문번호 (DEP-[A-Za-z0-9-]+)");
    /** "… — 발주 #12", "(주문번호: #12)", "(#12 - 품목)", "(발주 #12, 신고 #3)" */
    static final Pattern ORDER = Pattern.compile("(?:발주 |주문번호: |\\()#(\\d+)");
    /** "수량 부족 환불 (발주 #12, 신고 #3)" */
    static final Pattern ISSUE = Pattern.compile("신고 #(\\d+)");
    /** "품목 반려 부분 환불 (#12 - 원두)" */
    static final Pattern PARTIAL_ITEM = Pattern.compile("\\(#\\d+ - (.+)\\)$");

    private final DepositHistoryRepository historyRepository;
    private final ChargeRequestRepository chargeRequestRepository;
    private final CardChargeRepository cardChargeRepository;
    private final CardChargeCancelRepository cardCancelRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final ChangeRequestRepository changeRequestRepository;

    /** 비어 있는 거래를 size건까지 채운다. 채운 건수를 종류별로 돌려준다 (비면 더 채울 것이 없다) */
    @Transactional
    public Map<DepositSourceType, Integer> fillBatch(int size) {
        Map<DepositSourceType, Integer> filled = new EnumMap<>(DepositSourceType.class);
        for (DepositHistory h : historyRepository.findBySourceTypeIsNullOrderByIdAsc(PageRequest.of(0, size))) {
            DepositSource source = resolve(h);
            if (h.fillLegacySource(source)) {
                filled.merge(source.type(), 1, Integer::sum);
            }
        }
        return filled;
    }

    DepositSource resolve(DepositHistory h) {
        String desc = h.getDescription() == null ? "" : h.getDescription();
        return switch (h.getType()) {
            case CHARGE -> charge(desc);
            case CARD_CANCEL, CARD_CANCEL_REVERT -> cardCancel(h, desc);
            case PAYMENT, REFUND -> orderMoney(h, desc);
        };
    }

    private DepositSource charge(String desc) {
        Optional<String> cardNo = match(CARD_ORDER, desc);
        if (cardNo.isPresent()) {
            return cardNo.flatMap(cardChargeRepository::findByOrderId)
                    .map(card -> DepositSource.cardCharge(card.getId())).orElse(unknown());
        }
        Optional<Long> requestId = matchLong(CHARGE_REQUEST, desc);
        if (requestId.isPresent()) {
            return requestId.filter(chargeRequestRepository::existsById).map(DepositSource::chargeRequest).orElse(unknown());
        }
        // 번호가 하나도 없는 충전은 본사가 신청 없이 직접 지급한 것뿐이었다 (가맹 초기 예치금, 수동 충전)
        return DepositSource.manual();
    }

    private DepositSource cardCancel(DepositHistory h, String desc) {
        Optional<CardChargeCancel> cancel = cardCancelRepository.findFirstByDeductHistoryIdOrRevertHistoryId(h.getId(), h.getId());
        if (cancel.isPresent()) return DepositSource.cardCancel(cancel.get().getId());
        // 취소 요청과 이어지지 않은 기록은 원래 카드 결제만 안다
        return match(CARD_ORDER, desc).flatMap(cardChargeRepository::findByOrderId)
                .map(card -> new DepositSource(DepositSourceType.CARD_CHARGE, card.getId(), null)).orElse(unknown());
    }

    private DepositSource orderMoney(DepositHistory h, String desc) {
        Long orderId = h.getRelatedOrderId() != null ? h.getRelatedOrderId() : matchLong(ORDER, desc).orElse(null);
        if (orderId == null) {
            // 발주 번호가 없는 환불은 본사가 직접 한 환불이었다. 다만 예전 재고 부족 자동 환불은 설명에 발주 번호가 없어
            // 어느 발주인지 모른다 — 직접 환불로 적지 않는다. 발주 없는 결제는 없었으므로 알 수 없음으로 둔다
            boolean manualRefund = h.getType() == TransactionType.REFUND && !desc.contains("재고 부족");
            return manualRefund ? DepositSource.manual() : unknown();
        }
        Optional<OrderRequest> found = orderRequestRepository.findWithDetailsGraphById(orderId);
        if (found.isEmpty()) return unknown();
        OrderRequest order = found.get();

        Optional<Long> issueId = matchLong(ISSUE, desc);
        if (issueId.isPresent()) {
            return issueId.flatMap(changeRequestRepository::findById).map(ChangeRequest::getId)
                    .map(id -> DepositSource.deliveryIssue(orderId, id)).orElse(unknown());
        }
        if (h.getType() == TransactionType.PAYMENT) {
            return DepositSource.ofOrder(desc.contains("수량 변경") ? DepositSourceType.ORDER_CHANGE : DepositSourceType.ORDER_PAYMENT, orderId);
        }
        Optional<String> item = match(PARTIAL_ITEM, desc);
        if (desc.contains("품목 반려") && item.isPresent()) {
            List<OrderDetail> same = order.getOrderDetails().stream()
                    .filter(d -> d.getItem() != null && item.get().equals(d.getItem().getName())).toList();
            // 같은 이름의 품목이 둘이면 어느 줄인지 모른다. 발주까지만 적는다
            return same.size() == 1 ? DepositSource.orderItem(orderId, same.get(0).getOrderDetailId())
                    : DepositSource.ofOrder(DepositSourceType.ORDER, orderId);
        }
        DepositSourceType type = desc.contains("재고 부족") ? DepositSourceType.ORDER_STOCK_SHORT
                : desc.contains("반려") ? DepositSourceType.ORDER_REJECT
                : desc.contains("수량 변경") ? DepositSourceType.ORDER_CHANGE
                : desc.contains("취소") ? DepositSourceType.ORDER_CANCEL
                : DepositSourceType.ORDER;
        return DepositSource.ofOrder(type, orderId);
    }

    private static DepositSource unknown() {
        return new DepositSource(DepositSourceType.UNKNOWN, null, null);
    }

    private static Optional<String> match(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    private static Optional<Long> matchLong(Pattern p, String text) {
        return match(p, text).map(Long::valueOf);
    }
}
