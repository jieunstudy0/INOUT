package com.jstudy.inout.payment.service;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.dto.DepositHistoryDetailDto.*;
import com.jstudy.inout.payment.entity.*;
import com.jstudy.inout.payment.repository.CardChargeCancelRepository;
import com.jstudy.inout.payment.repository.CardChargeRepository;
import com.jstudy.inout.payment.repository.ChargeRequestRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestItem;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 예치금 거래 한 건의 상세.
 *
 * 원래 건은 거래 내역의 원래 건 칸(source_type, source_id)과 발주 번호 칸(related_order_id)으로만 찾는다.
 * 설명 글은 사람이 읽는 글이라 화면에 그대로 보여 줄 뿐 읽어서 판단하지 않는다 — 문구를 바꿔도 상세가 깨지지 않게.
 * 칸이 생기기 전 기록은 LegacyDepositSourceBackfill이 한 번 채운다. 원래 건을 모르면(UNKNOWN·빈 칸·지워진 건)
 * "직접 지급"처럼 추측하지 않고 모른다고 안내한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DepositHistoryDetailService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static final Map<CardCancelStatus, String> CANCEL_STATUS = Map.of(
            CardCancelStatus.REQUESTED, "본사 확인 중",
            CardCancelStatus.CANCELLING, "카드 취소 중",
            CardCancelStatus.DONE, "취소 완료",
            CardCancelStatus.REJECTED, "반려",
            CardCancelStatus.FAILED, "취소 실패",
            CardCancelStatus.WITHDRAWN, "요청 거둠");
    private static final Map<CardChargeStatus, String> CARD_STATUS = Map.of(
            CardChargeStatus.READY, "결제 대기",
            CardChargeStatus.CONFIRMING, "승인 중",
            CardChargeStatus.DONE, "결제 완료",
            CardChargeStatus.FAILED, "결제 실패");
    private static final Map<ChargeStatus, String> CHARGE_STATUS = Map.of(
            ChargeStatus.PENDING, "승인 대기",
            ChargeStatus.APPROVED, "승인 완료",
            ChargeStatus.REJECTED, "반려");

    private final DepositHistoryRepository historyRepository;
    private final ChargeRequestRepository chargeRequestRepository;
    private final CardChargeRepository cardChargeRepository;
    private final CardChargeCancelRepository cardCancelRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final ChangeRequestRepository changeRequestRepository;
    private final UserRepository userRepository;
    private final DepositEmpService depositEmpService;

    /** 누가 보는지. 화면 주소와 보여 줄 항목이 다르다 */
    enum Viewer { ADMIN, OWNER, EMPLOYEE }

    public Response forAdmin(Long historyId) {
        return build(find(historyId), Viewer.ADMIN);
    }

    /** 점주: 자기 매장 계좌의 거래만. 다른 매장 거래는 있는지도 알리지 않는다 */
    public Response forStore(Long historyId, Long storeId) {
        DepositHistory h = find(historyId);
        Store store = h.getDepositAccount().getStore();
        if (store == null || !store.getId().equals(storeId)) {
            throw new InoutException(ErrorCode.DEPOSIT_HISTORY_NOT_FOUND);
        }
        return build(h, Viewer.OWNER);
    }

    /** 직원: [매장 예치금] 목록에 보이는 계좌(소속 매장 계좌)의 거래만 */
    public Response forEmployee(Long historyId, Long userId) {
        DepositHistory h = find(historyId);
        Long accountId = depositEmpService.myAccount(userId).map(DepositAccount::getId).orElse(null);
        if (!h.getDepositAccount().getId().equals(accountId)) {
            throw new InoutException(ErrorCode.DEPOSIT_HISTORY_NOT_FOUND);
        }
        return build(h, Viewer.EMPLOYEE);
    }

    private DepositHistory find(Long id) {
        return historyRepository.findById(id).orElseThrow(() -> new InoutException(ErrorCode.DEPOSIT_HISTORY_NOT_FOUND));
    }

    private Response build(DepositHistory h, Viewer viewer) {
        Ctx c = new Ctx(h, viewer);
        switch (h.getType()) {
            case CHARGE -> charge(c);
            case CARD_CANCEL, CARD_CANCEL_REVERT -> cardCancel(c);
            case PAYMENT, REFUND -> orderMoney(c);
        }
        c.steps.sort(Comparator.comparing(Step::getAt, Comparator.nullsLast(Comparator.naturalOrder())));

        boolean in = incoming(h.getType());
        Long after = h.getBalanceAfter();
        Map<Long, User> people = people(h.getRequestedBy(), h.getProcessedBy());
        return Response.builder()
                .id(h.getId())
                .type(h.getType().name())
                .typeLabel(typeLabel(h.getType()))
                .incoming(in)
                .amount(h.getAmount())
                .balanceAfter(after)
                .balanceBefore(after == null ? null : in ? after - h.getAmount() : after + h.getAmount())
                .description(h.getDescription())
                .createdAt(h.getCreatedAt())
                .storeName(storeName(h.getDepositAccount()))
                .requester(person(people.get(h.getRequestedBy())))
                .processor(person(people.get(h.getProcessedBy())))
                .adminMemo(viewer == Viewer.ADMIN ? h.getAdminMemo() : null)
                .source(c.source)
                .summary(c.summary)
                .steps(c.steps)
                .sections(c.sections)
                .order(c.order)
                .related(c.related)
                .build();
    }

    // ── 충전 ─────────────────────────────────────────────

    private void charge(Ctx c) {
        DepositSourceType type = c.h.getSourceType();
        if (type == DepositSourceType.MANUAL) {
            c.source = Source.MANUAL;
            c.summary = "본사가 충전 신청 없이 직접 지급했습니다.";
            c.step("본사가 직접 지급", c.h.getCreatedAt(), name(userOf(c.h.getProcessedBy())), c.h.getDescription(), true);
            return;
        }
        Optional<CardCharge> card = type == DepositSourceType.CARD_CHARGE
                ? cardChargeRepository.findById(c.h.getSourceId()) : Optional.empty();
        if (card.isPresent()) {
            CardCharge charge = card.get();
            c.source = Source.CARD_CHARGE;
            c.summary = "점주가 카드로 결제해 본사 승인 없이 바로 충전했습니다.";
            staffRequest(c, charge.getChangeRequestId(), "직원이 충전을 요청함");
            c.step("결제창에서 결제 시작", charge.getCreatedAt(), name(charge.getUser()), money(charge.getAmount()), false);
            c.step("카드 결제 승인", charge.getApprovedAt(), "결제사", charge.getMethod(), false);
            c.step("매장 예치금에 충전", c.h.getCreatedAt(), null, money(c.h.getAmount()), true);
            cardCancelsAfter(c, charge);
            c.sections.add(cardSection("카드 결제", charge, c.viewer));
            return;
        }
        Optional<ChargeRequest> request = type == DepositSourceType.CHARGE_REQUEST
                ? chargeRequestRepository.findById(c.h.getSourceId()) : Optional.empty();
        if (request.isPresent()) {
            ChargeRequest r = request.get();
            long approved = r.getApprovedAmount() != null ? r.getApprovedAmount() : r.getAmount();
            boolean adjusted = approved != r.getAmount();
            c.source = Source.CHARGE_REQUEST;
            c.summary = adjusted
                    ? "점주가 본사에 충전을 신청했고, 본사가 금액을 조정해 승인했습니다."
                    : "점주가 본사에 충전을 신청했고, 본사가 승인해 충전했습니다.";
            staffRequest(c, r.getChangeRequestId(), "직원이 충전을 요청함");
            c.step("점주가 본사에 충전 신청", r.getRequestDate(), name(r.getRequestUser()), money(r.getAmount())
                    + (blank(r.getReason()) ? "" : " · " + r.getReason()), false);
            c.step(adjusted ? "본사가 금액을 조정해 승인" : "본사 승인", r.getProcessDate(), name(r.getProcessor()),
                    adjusted ? money(r.getAmount()) + " → " + money(approved) + " · " + r.getAdjustReason() : null, false);
            c.step("매장 예치금에 충전", c.h.getCreatedAt(), null, money(c.h.getAmount()), true);

            List<Row> rows = new ArrayList<>();
            rows.add(row("신청 번호", "#" + r.getId(), c.admin() ? "/admin/deposit/charges/" + r.getId() : null));
            rows.add(row("상태", CHARGE_STATUS.getOrDefault(r.getStatus(), String.valueOf(r.getStatus()))));
            rows.add(row("신청한 사람", nameWithRole(r.getRequestUser())));
            rows.add(row("신청 금액", money(r.getAmount())));
            rows.add(row("승인 금액", money(approved)));
            if (adjusted) rows.add(row("조정 사유", r.getAdjustReason()));
            rows.add(row("신청 사유", blank(r.getReason()) ? "-" : r.getReason()));
            rows.add(row("신청 시각", time(r.getRequestDate())));
            rows.add(row("승인한 사람", nameWithRole(r.getProcessor())));
            rows.add(row("승인 시각", time(r.getProcessDate())));
            c.sections.add(Section.builder().title("충전 신청").rows(rows).build());
            return;
        }
        unknown(c);
    }

    // ── 카드 충전 취소 ────────────────────────────────────

    private void cardCancel(Ctx c) {
        boolean revert = c.h.getType() == TransactionType.CARD_CANCEL_REVERT;
        DepositSourceType type = c.h.getSourceType();
        Optional<CardChargeCancel> found = type == DepositSourceType.CARD_CANCEL
                ? cardCancelRepository.findById(c.h.getSourceId()) : Optional.empty();
        if (found.isEmpty()) {
            // 취소 요청과 이어지지 않은 예전 기록은 원래 카드 결제만 안다
            Optional<CardCharge> card = type == DepositSourceType.CARD_CHARGE
                    ? cardChargeRepository.findById(c.h.getSourceId()) : Optional.empty();
            if (card.isEmpty()) {
                unknown(c);
                return;
            }
            c.source = Source.CARD_CANCEL;
            c.summary = revert ? "결제사가 카드 취소를 거절해, 먼저 뺀 예치금을 되돌렸습니다."
                    : "카드 충전을 취소하며 예치금에서 뺐습니다.";
            c.sections.add(cardSection("원래 카드 결제", card.get(), c.viewer));
            c.step(c.typeLabel(), c.h.getCreatedAt(), null, money(c.h.getAmount()), true);
            return;
        }
        c.source = Source.CARD_CANCEL;
        CardChargeCancel x = found.get();
        CardCharge card = x.getCardCharge();
        c.summary = revert
                ? "본사가 승인해 예치금에서 먼저 뺐지만 결제사가 카드 취소를 거절해, 뺀 돈을 다시 넣었습니다."
                : "점주가 카드 충전 취소를 요청했고, 본사가 승인해 카드로 돌려주기 전에 예치금에서 먼저 뺐습니다."
                        + (x.getStatus() == CardCancelStatus.DONE ? " 카드 결제도 취소됐습니다." : "");
        c.step("카드 결제", card.getApprovedAt(), name(card.getUser()), money(card.getAmount()), false);
        c.step("점주가 취소 요청", x.getCreatedAt(), name(x.getRequester()), money(x.getAmount()) + " · " + x.getReason(), false);
        c.step("본사 승인, 예치금에서 뺌", x.getApprovedAt(), name(x.getProcessor()), money(x.getAmount()), !revert);
        if (x.getStatus() == CardCancelStatus.DONE) {
            c.step("카드 결제 취소 완료", x.getCanceledAt(), "결제사", "카드사에 따라 반영까지 며칠 걸릴 수 있습니다", false);
        }
        if (revert) {
            // 거절 시각은 되돌린 거래를 저장한 뒤에 적혀 몇 밀리초 늦다. 순서가 뒤집히지 않게 되돌린 때보다 늦지 않게 둔다
            LocalDateTime declinedAt = x.getProcessedAt() == null || x.getProcessedAt().isAfter(c.h.getCreatedAt())
                    ? c.h.getCreatedAt() : x.getProcessedAt();
            c.step("결제사가 취소를 거절", declinedAt, "결제사", x.getFailMessage(), false);
            c.step("뺀 예치금을 되돌림", c.h.getCreatedAt(), null, money(c.h.getAmount()), true);
        }

        List<Row> rows = new ArrayList<>();
        rows.add(row("요청 번호", "#" + x.getId(), c.admin() ? "/admin/deposit/card-cancels/" + x.getId() : null));
        rows.add(row("상태", CANCEL_STATUS.getOrDefault(x.getStatus(), String.valueOf(x.getStatus()))));
        rows.add(row("취소 금액", money(x.getAmount())));
        rows.add(row("취소 사유", blank(x.getReason()) ? "-" : x.getReason()));
        rows.add(row("요청한 사람", nameWithRole(x.getRequester())));
        rows.add(row("요청 시각", time(x.getCreatedAt())));
        rows.add(row("승인한 사람", nameWithRole(x.getProcessor())));
        rows.add(row("승인 시각", time(x.getApprovedAt())));
        if (x.getCanceledAt() != null) rows.add(row("카드 취소 시각", time(x.getCanceledAt())));
        if (!blank(x.getFailMessage())) rows.add(row("결제사 거절 사유", x.getFailMessage()));
        c.sections.add(Section.builder().title("카드 충전 취소 요청").rows(rows).build());
        c.sections.add(cardSection("원래 카드 결제", card, c.viewer));
    }

    // ── 발주 결제·환불 ────────────────────────────────────

    private void orderMoney(Ctx c) {
        DepositHistory h = c.h;
        DepositSourceType type = h.getSourceType();
        if (type == DepositSourceType.MANUAL) {
            c.source = Source.MANUAL;
            c.summary = h.getType() == TransactionType.REFUND
                    ? "본사가 발주와 상관없이 직접 환불했습니다." : "본사가 발주와 상관없이 직접 처리했습니다.";
            c.step(c.typeLabel(), h.getCreatedAt(), name(userOf(h.getProcessedBy())), h.getDescription(), true);
            return;
        }
        Optional<ChangeRequest> issue = type == DepositSourceType.DELIVERY_ISSUE
                ? changeRequestRepository.findById(h.getSourceId()) : Optional.empty();
        Optional<OrderRequest> order = !isOrderSource(type) || h.getRelatedOrderId() == null ? Optional.empty()
                : orderRequestRepository.findWithDetailsGraphById(h.getRelatedOrderId());
        if (order.isEmpty() || (type == DepositSourceType.DELIVERY_ISSUE && issue.isEmpty())) {
            unknown(c);
            return;
        }
        OrderRequest o = order.get();
        c.source = issue.isPresent() ? Source.DELIVERY_ISSUE : Source.ORDER;
        c.summary = orderSummary(h, o, issue.orElse(null));

        c.step("직원이 발주 기안", o.getRequestDate(), name(o.getRequestUser()), null, false);
        if (o.getProcessDate() != null && o.getProcessUser() != null) {
            // 처리한 사람은 본사일 수도(승인·반려), 점주일 수도(직원 요청으로 취소) 있어 이름 옆에 역할을 붙인다
            c.step("발주 상태: " + o.getStatus().getDescription(), o.getProcessDate(), nameWithRole(o.getProcessUser()),
                    blank(o.getRejectReason()) ? null : o.getRejectReason(), false);
        }
        // 같은 발주에서 오간 예치금 거래 (이 거래 포함)
        List<DepositHistory> money = historyRepository
                .findByDepositAccountIdAndRelatedOrderIdOrderByCreatedAtAscIdAsc(h.getDepositAccount().getId(), o.getId());
        for (DepositHistory d : money) {
            boolean current = d.getId().equals(h.getId());
            c.step((current ? "이 거래 · " : "") + typeLabel(d.getType()), d.getCreatedAt(), null,
                    (incoming(d.getType()) ? "+" : "−") + money(d.getAmount()) + " · " + d.getDescription(), current);
            c.related.add(Related.builder().id(d.getId()).type(d.getType().name()).typeLabel(typeLabel(d.getType()))
                    .incoming(incoming(d.getType())).amount(d.getAmount()).description(d.getDescription())
                    .createdAt(d.getCreatedAt()).current(current).build());
        }

        Set<Long> focusDetails = new HashSet<>();
        if (type == DepositSourceType.ORDER_ITEM) focusDetails.add(h.getSourceId());   // 반려해 환불한 그 품목
        issue.ifPresent(r -> {
            c.step("매장이 " + issueLabel(r) + " 신고", r.getCreatedAt(), name(r.getRequester()), r.getTitle(), false);
            if (r.getHandledAt() != null) {
                c.step("본사가 신고 처리 · " + r.getStatus().getLabel(), r.getHandledAt(), name(r.getHandledBy()), null, false);
            }
            List<Row> rows = new ArrayList<>();
            rows.add(row("신고 번호", "#" + r.getId(), c.home() + "/requests/" + r.getId()));
            rows.add(row("종류", issueLabel(r)));
            rows.add(row("상태", r.getStatus().getLabel()));
            rows.add(row("신고한 사람", nameWithRole(r.getRequester())));
            rows.add(row("접수 시각", time(r.getCreatedAt())));
            for (ChangeRequestItem item : r.getItems()) {
                Integer confirmed = item.getConfirmedQuantity();
                // 본사가 확인했으면 확인한 수량, 아직이면 신고한 수량이 있는 품목만 짚는다 (0 = 문제없음·고르지 않은 줄)
                if (confirmed != null ? confirmed > 0 : item.getQuantity() > 0) {
                    focusDetails.add(item.getOrderDetail().getOrderDetailId());
                }
                String reported = item.getQuantity() > 0 ? "신고 " + item.getQuantity() + "개" : "신고 때 고르지 않음";
                String checked = confirmed == null ? "본사 확인 전" : confirmed > 0 ? "본사 확인 " + confirmed + "개" : "본사 확인: 문제없음";
                rows.add(row(item.getOrderDetail().getItem().getName(), reported + " · " + checked));
            }
            c.sections.add(Section.builder().title("배송 신고").rows(rows).build());
        });

        List<Row> rows = new ArrayList<>();
        rows.add(row("발주 번호", "#" + o.getId(), c.home() + "/orders/" + o.getId()));
        rows.add(row("상태", o.getStatus().getDescription()));
        rows.add(row("기안한 사람", nameWithRole(o.getRequestUser())));
        rows.add(row("기안 시각", time(o.getRequestDate())));
        if (o.getProcessUser() != null) rows.add(row("처리한 사람", nameWithRole(o.getProcessUser())));
        if (o.getProcessDate() != null) rows.add(row("처리 시각", time(o.getProcessDate())));
        if (!blank(o.getRejectReason())) rows.add(row("반려·취소 사유", o.getRejectReason()));
        c.sections.add(0, Section.builder().title("발주").rows(rows).build());

        List<OrderLine> lines = new ArrayList<>();
        for (OrderDetail d : o.getOrderDetails()) {
            long unit = d.getItemPriceSnapshot() == null ? 0 : d.getItemPriceSnapshot();
            int qty = d.getRequestQuantity() == null ? 0 : d.getRequestQuantity();
            lines.add(OrderLine.builder()
                    .itemName(d.getItem().getName())
                    .quantity(qty).unitPrice(unit).subtotal(unit * qty)
                    .statusLabel(d.getStatus().getDescription())
                    .refundedQuantity(d.getRefundedQuantity())
                    .focus(focusDetails.contains(d.getOrderDetailId()))
                    .build());
        }
        c.order = OrderInfo.builder().id(o.getId()).statusLabel(o.getStatus().getDescription())
                .totalPrice(o.getTotalPrice() == null ? 0 : o.getTotalPrice())
                .link(c.home() + "/orders/" + o.getId())
                .lines(lines).build();
    }

    private static boolean isOrderSource(DepositSourceType type) {
        return switch (type) {
            case ORDER_PAYMENT, ORDER_CHANGE, ORDER_CANCEL, ORDER_REJECT, ORDER_STOCK_SHORT, ORDER, ORDER_ITEM, DELIVERY_ISSUE -> true;
            default -> false;
        };
    }

    /** 한 줄 요약. 설명 글이 아니라 원래 건 종류로 정한다 */
    private static String orderSummary(DepositHistory h, OrderRequest o, ChangeRequest issue) {
        boolean pay = h.getType() == TransactionType.PAYMENT;
        return switch (h.getSourceType()) {
            case ORDER_PAYMENT -> o.getRequestUser() != null && "점주".equals(roleOf(o.getRequestUser()))
                    ? "점주가 직접 발주하며 매장 예치금으로 결제했습니다."
                    : "점주가 직원의 발주를 승인하며 매장 예치금으로 결제했습니다.";
            case ORDER_CHANGE -> pay ? "점주가 결제한 발주의 수량을 늘려, 늘어난 금액만 더 결제했습니다."
                    : "점주가 결제한 발주의 수량을 줄여, 줄어든 금액만 환불했습니다.";
            case ORDER_CANCEL -> "결제한 발주를 취소해, 결제한 금액을 환불했습니다.";
            case ORDER_REJECT -> "본사가 발주를 반려해, 결제한 금액을 모두 환불했습니다.";
            case ORDER_STOCK_SHORT -> "본사 재고가 모자라 발주가 자동으로 취소되고, 결제한 금액을 모두 환불했습니다.";
            case ORDER_ITEM -> "본사가 발주 품목 일부를 반려해, 그 품목 금액만 환불했습니다.";
            case DELIVERY_ISSUE -> "매장이 " + issueLabel(issue) + "을 신고했고, 본사가 확인한 수량만큼 발주 때 단가로 환불했습니다.";
            default -> pay ? "발주와 관련해 결제했습니다." : "발주와 관련해 환불했습니다.";
        };
    }

    /** 원래 건을 모를 때. 직접 지급·환불이라고 추측하지 않는다 */
    private void unknown(Ctx c) {
        c.source = Source.UNKNOWN;
        c.summary = "원래 건 정보가 남아 있지 않은 기록입니다. 금액과 잔액, 설명만 보여 드립니다.";
        c.step(c.typeLabel(), c.h.getCreatedAt(), name(userOf(c.h.getProcessedBy())), c.h.getDescription(), true);
    }

    // ── 공통 ─────────────────────────────────────────────

    /** 직원이 [예치금 충전 요청]에서 시작한 충전이면 그 요청 */
    private void staffRequest(Ctx c, Long changeRequestId, String label) {
        if (changeRequestId == null) return;
        changeRequestRepository.findById(changeRequestId).ifPresent(r -> {
            c.step(label, r.getCreatedAt(), name(r.getRequester()), r.getTitle(), false);
            c.sections.add(Section.builder().title("직원 충전 요청").rows(List.of(
                    row("요청 번호", "#" + r.getId(), c.staffDepositRequests()),
                    row("요청한 사람", nameWithRole(r.getRequester())),
                    row("요청 시각", time(r.getCreatedAt())),
                    row("내용", blank(r.getContent()) ? r.getTitle() : r.getContent()))).build());
        });
    }

    /** 이 카드 결제에 나중에 들어온 취소 요청 */
    private void cardCancelsAfter(Ctx c, CardCharge charge) {
        for (CardChargeCancel x : cardCancelRepository.findByCardChargeIdInOrderByIdDesc(List.of(charge.getId()))) {
            c.step("카드 충전 취소 요청 #" + x.getId(), x.getCreatedAt(), name(x.getRequester()),
                    money(x.getAmount()) + " · " + CANCEL_STATUS.getOrDefault(x.getStatus(), String.valueOf(x.getStatus())), false);
        }
    }

    /** 직원에게는 점주 카드의 번호·영수증을 보여 주지 않는다 (결제 수단·금액·시각만) */
    private static Section cardSection(String title, CardCharge card, Viewer viewer) {
        boolean payerSide = viewer != Viewer.EMPLOYEE;
        List<Row> rows = new ArrayList<>();
        rows.add(row("주문번호", card.getOrderId()));
        rows.add(row("상태", CARD_STATUS.getOrDefault(card.getStatus(), String.valueOf(card.getStatus()))));
        rows.add(row("결제 금액", money(card.getAmount())));
        rows.add(row("결제 수단", blank(card.getMethod()) ? "-" : card.getMethod()));
        if (payerSide) rows.add(row("카드 번호", blank(card.getCardNumber()) ? "-" : card.getCardNumber()));
        rows.add(row("결제한 사람", nameWithRole(card.getUser())));
        rows.add(row("결제 승인 시각", time(card.getApprovedAt())));
        long cancelled = card.getCancelledAmount() == null ? 0 : card.getCancelledAmount();
        rows.add(row("카드로 돌려준 금액", money(cancelled)));
        if (card.getStatus() == CardChargeStatus.DONE) rows.add(row("더 취소할 수 있는 금액", money(card.cancellableAmount())));
        if (payerSide && !blank(card.getReceiptUrl())) {
            rows.add(Row.builder().label("영수증").value("결제사 영수증 보기").externalLink(card.getReceiptUrl()).build());
        }
        return Section.builder().title(title).rows(rows).build();
    }

    private Map<Long, User> people(Long... ids) {
        Set<Long> set = new HashSet<>();
        for (Long id : ids) if (id != null) set.add(id);
        Map<Long, User> map = new HashMap<>();
        if (!set.isEmpty()) userRepository.findAllByIdIn(set).forEach(u -> map.put(u.getId(), u));
        return map;
    }

    private User userOf(Long id) {
        return id == null ? null : userRepository.findById(id).orElse(null);
    }

    private static Person person(User u) {
        return u == null ? null : Person.builder().name(UserDisplayNames.displayName(u)).role(roleOf(u)).build();
    }

    private static String roleOf(User u) {
        Set<String> roles = new HashSet<>();
        u.getUserRoles().forEach(ur -> roles.add(ur.getRole().getRoleName()));
        if (roles.contains("ROLE_ADMIN")) return "본사 관리자";
        if (roles.contains("ROLE_OWNER")) return "점주";
        return "직원";
    }

    private static String name(User u) {
        return u == null ? null : UserDisplayNames.displayName(u);
    }

    private static String nameWithRole(User u) {
        return u == null ? "-" : UserDisplayNames.displayName(u) + " (" + roleOf(u) + ")";
    }

    private static String issueLabel(ChangeRequest r) {
        return r.getIssueType() != null ? r.getIssueType().getLabel() : r.getCategory().getLabel();
    }

    private static String storeName(DepositAccount a) {
        if (a.getStore() != null) return a.getStore().getName();
        return a.getUser() != null ? a.getUser().getName() : "-";
    }

    private static boolean incoming(TransactionType t) {
        return t == TransactionType.CHARGE || t == TransactionType.REFUND || t == TransactionType.CARD_CANCEL_REVERT;
    }

    private static String typeLabel(TransactionType t) {
        return switch (t) {
            case CHARGE -> "충전";
            case PAYMENT -> "결제";
            case REFUND -> "환불";
            case CARD_CANCEL -> "카드 취소";
            case CARD_CANCEL_REVERT -> "취소 되돌림";
        };
    }

    private static Row row(String label, String value) {
        return row(label, value, null);
    }

    private static Row row(String label, String value, String link) {
        return Row.builder().label(label).value(value == null ? "-" : value).link(link).build();
    }

    private static String money(Long v) {
        return v == null ? "-" : String.format("%,d원", v);
    }

    private static String money(long v) {
        return String.format("%,d원", v);
    }

    private static String time(LocalDateTime t) {
        return t == null ? "-" : t.format(TIME);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    /** 상세 하나를 만드는 동안 모으는 것 */
    private static final class Ctx {
        final DepositHistory h;
        final Viewer viewer;
        Source source;
        String summary;
        final List<Step> steps = new ArrayList<>();
        final List<Section> sections = new ArrayList<>();
        OrderInfo order;
        final List<Related> related = new ArrayList<>();

        Ctx(DepositHistory h, Viewer viewer) {
            this.h = h;
            this.viewer = viewer;
        }

        boolean admin() {
            return viewer == Viewer.ADMIN;
        }

        /** 화면 주소 앞부분 */
        String home() {
            return switch (viewer) {
                case ADMIN -> "/admin";
                case OWNER -> "/owner";
                case EMPLOYEE -> "/emp";
            };
        }

        /** 직원의 예치금 충전 요청은 수정 요청 목록이 아니라 [예치금 → 충전 요청]에서 본다. 본사는 다루지 않는다 */
        String staffDepositRequests() {
            return switch (viewer) {
                case ADMIN -> null;
                case OWNER -> "/owner/deposit/requests";
                case EMPLOYEE -> "/emp/deposit/requests";
            };
        }

        String typeLabel() {
            return DepositHistoryDetailService.typeLabel(h.getType());
        }

        void step(String label, LocalDateTime at, String actor, String note, boolean current) {
            if (at == null && !current) return;   // 일어나지 않은 단계는 넣지 않는다
            steps.add(Step.builder().label(label).at(at).actor(actor).note(note).current(current).build());
        }
    }
}
