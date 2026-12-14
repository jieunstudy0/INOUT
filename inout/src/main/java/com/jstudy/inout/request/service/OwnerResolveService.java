package com.jstudy.inout.request.service;

import com.jstudy.inout.common.auth.dto.UserDetailDto;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.service.UserManageService;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.repository.AnnualLeaveRepository;
import com.jstudy.inout.leave.service.AnnualLeaveService;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.order.service.OrderChangeService;
import com.jstudy.inout.order.service.OrderChangeService.LineQuantity;
import com.jstudy.inout.order.service.OrderChangeService.OrderChange;
import com.jstudy.inout.request.dto.OwnerResolveDtos.CancelResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.LeaveResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.LeaveTarget;
import com.jstudy.inout.request.dto.OwnerResolveDtos.OrderResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.OrderTarget;
import com.jstudy.inout.request.dto.OwnerResolveDtos.OrderTargetLine;
import com.jstudy.inout.request.dto.OwnerResolveDtos.ProfileResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.ProfileTarget;
import com.jstudy.inout.request.dto.OwnerResolveDtos.StockResolve;
import com.jstudy.inout.request.dto.OwnerResolveDtos.StockTarget;
import com.jstudy.inout.request.dto.OwnerResolveDtos.TargetOption;
import com.jstudy.inout.request.dto.OwnerResolveDtos.Task;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.AdjustRequest;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.service.StoreStockService;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 점주가 직원에게 받은 요청을 요청 상세에서 바로 고친다: 매장 재고 정정, 발주 수정·취소, 연차 변경·취소, 내 정보 수정.
 * - 실제 데이터를 고치는 것과 요청을 '완료'로 바꾸는 것이 한 트랜잭션이다 (고쳤는데 요청이 남거나, 완료인데 안 고쳐진 일이 없게).
 * - 고치는 규칙(재고 기록, 예치금, 날짜 겹침)은 각 도메인 서비스가 맡는다. 여기서는 누가 어떤 요청으로 고치는지만 확인한다.
 * - 같은 요청을 두 번 처리하지 않게 요청 행을 먼저 잠근다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class OwnerResolveService {

    private static final int MAX_MESSAGE = 255;
    /** 지난 연차는 이만큼 전에 끝난 것까지 고를 수 있다 */
    private static final int PAST_LEAVE_DAYS = 30;
    private static final List<OrderStatus> CHANGEABLE_ORDERS = Arrays.stream(OrderStatus.values())
            .filter(s -> s == OrderStatus.REQUESTED || s.isAwaitingHq()).toList();
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM/dd");

    private final ChangeRequestRepository requestRepository;
    private final ChangeRequestService changeRequestService;
    private final ChangeRequestNotices notices;
    private final UserRepository userRepository;
    private final StoreStockRepository storeStockRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final AnnualLeaveRepository annualLeaveRepository;
    private final StoreStockService storeStockService;
    private final OrderChangeService orderChangeService;
    private final AnnualLeaveService annualLeaveService;
    private final UserManageService userManageService;

    // ── 조회 ─────────────────────────────────────────────────────────

    /** 요청을 보낼 때 고를 수 있는 대상: 매장 재고는 우리 매장 것, 발주와 연차는 내가 올린 것 중 아직 바꿀 수 있는 것 */
    public List<TargetOption> getTargets(Long userId, ChangeRequestCategory category) {
        return optionsFor(loadUser(userId), category.targetType());
    }

    /** 처리 칸에 보여 줄 대상의 지금 값. targetId는 대상을 고르지 않고 보낸 요청에서 점주가 고른 것 */
    public Task getTask(Long userId, ActorRole role, Long requestId, Long targetId) {
        ChangeRequest r = requestRepository.findById(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        changeRequestService.requireHandler(userId, role, r);
        ChangeRequestRefType type = r.getCategory().targetType();
        if (r.getCategory() == ChangeRequestCategory.PROFILE_CHANGE) {
            User u = r.getRequester();
            return new Task(type, List.of(), null, null, null, new ProfileTarget(u.getId(), u.getName(), u.getPhone()));
        }
        Long id = linkedTarget(r) != null ? linkedTarget(r) : targetId;
        if (id != null && type != ChangeRequestRefType.NONE) {
            changeRequestService.resolveRefLabel(r.getStore().getId(), type, id);   // 우리 매장 것인지
        }
        return new Task(type, linkedTarget(r) != null ? List.of() : optionsFor(r.getRequester(), type),
                id == null || type != ChangeRequestRefType.STORE_STOCK ? null : toTarget(storeStockRepository.findById(id).orElseThrow()),
                id == null || type != ChangeRequestRefType.ORDER ? null : toTarget(orderRequestRepository.findWithDetailsGraphById(id).orElseThrow()),
                id == null || type != ChangeRequestRefType.LEAVE ? null : toTarget(annualLeaveRepository.findByIdWithUser(id).orElseThrow()),
                null);
    }

    private List<TargetOption> optionsFor(User user, ChangeRequestRefType type) {
        return switch (type) {
            case STORE_STOCK -> user.getStore() == null ? List.of()
                    : storeStockRepository.findAllByStoreWithItem(user.getStore().getId()).stream()
                            .map(s -> new TargetOption(s.getId(), s.getItem().getName(), "기록 " + number(s.getQuantity()) + "개")).toList();
            case ORDER -> orderRequestRepository.findByRequestUser_IdAndStatusInOrderByRequestDateDesc(user.getId(), CHANGEABLE_ORDERS).stream()
                    .filter(OrderChangeService::isChangeable)
                    .map(o -> new TargetOption(o.getId(), "발주 #" + o.getId(), o.getRequestDate().format(DAY) + " · " + itemsOf(o) + " · "
                            + number(o.getTotalPrice()) + "원 · " + (o.getStatus() == OrderStatus.REQUESTED ? "점주 결제 전" : "본사 승인 대기"))).toList();
            case LEAVE -> annualLeaveRepository.findOpenByUserId(user.getId(), LocalDate.now().minusDays(PAST_LEAVE_DAYS)).stream()
                    .map(l -> new TargetOption(l.getId(), "연차 " + period(l), l.getType().getDescription() + " · " + l.getStatus().getDescription())).toList();
            case NONE -> List.of();
        };
    }

    private static String itemsOf(OrderRequest o) {
        String first = o.getOrderDetails().get(0).getItem().getName();
        return o.getOrderDetails().size() == 1 ? first : first + " 외 " + (o.getOrderDetails().size() - 1) + "건";
    }

    private static StockTarget toTarget(StoreStock s) {
        return new StockTarget(s.getId(), s.getItem().getName(), s.getItem().getImageUrl(), s.getItem().getUnitDescription(), s.getQuantity());
    }

    private static OrderTarget toTarget(OrderRequest o) {
        return new OrderTarget(o.getId(), o.getStatus(), o.getStatus().isAwaitingHq(), OrderChangeService.isChangeable(o), o.getTotalPrice(),
                o.getRequestDate(), UserDisplayNames.displayName(o.getRequestUser()),
                o.getOrderDetails().stream().map(d -> new OrderTargetLine(d.getOrderDetailId(), d.getItem().getName(), d.getItem().getImageUrl(),
                        d.getItemPriceSnapshot(), d.getRequestQuantity())).toList());
    }

    private static LeaveTarget toTarget(AnnualLeave l) {
        return new LeaveTarget(l.getId(), l.getStartDate(), l.getEndDate(), l.getType(), l.getStatus(), l.getReason(), !l.getStatus().isClosed());
    }

    // ── 고치면서 요청 완료하기 ──────────────────────────────────────────

    /** 매장 재고를 실제 수량으로 맞춘다 */
    @Transactional
    public void resolveStock(Long ownerId, ActorRole role, Long requestId, StockResolve req) {
        ChangeRequest r = lockOpen(ownerId, role, requestId, ChangeRequestCategory.STOCK_CORRECTION);
        Long stockId = targetOf(r, req.targetId());
        // 고치기 전 수량을 답변에 적으므로, 다른 사람이 쓰거나 받는 중이 아니게 먼저 잠그고 읽는다
        StoreStock stock = storeStockRepository.findByIdWithLock(stockId)
                .orElseThrow(() -> new InoutException(ErrorCode.INVALID_REQUEST_TARGET));
        if (!stock.getStore().getId().equals(r.getStore().getId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        }
        int before = stock.getQuantity();
        storeStockService.adjust(ownerId, new AdjustRequest(stock.getItem().getItemId(), req.actualQuantity(), "수정 요청 #" + requestId + " 처리"));
        String name = stock.getItem().getName();
        finish(ownerId, r, stockId, before == req.actualQuantity()
                ? name + " 매장 재고는 기록과 실제가 " + number(before) + "개로 같아 바꾸지 않았습니다"
                : name + " 매장 재고를 " + number(before) + "개에서 " + number(req.actualQuantity()) + "개로 고쳤습니다", req.message());
    }

    /** 발주 수량을 고친다 (0이면 뺀다). 결제한 발주면 차액을 예치금에서 더 결제하거나 돌려준다 */
    @Transactional
    public void resolveOrder(Long ownerId, ActorRole role, Long requestId, OrderResolve req) {
        ChangeRequest r = lockOpen(ownerId, role, requestId, ChangeRequestCategory.ORDER_CHANGE);
        Long orderId = targetOf(r, req.targetId());
        OrderChange change = orderChangeService.changeQuantities(ownerId, orderId,
                req.lines().stream().map(l -> new LineQuantity(l.orderDetailId(), l.quantity())).toList());
        String money = !change.paid() || change.difference() == 0 ? ""
                : change.difference() > 0 ? " (예치금 " + number(change.difference()) + "원 추가 결제)"
                : " (예치금 " + number(-change.difference()) + "원 환불)";
        finish(ownerId, r, orderId, "발주 #" + orderId + "의 품목 " + change.changedLines() + "개 수량을 고쳤습니다" + money, req.message());
    }

    @Transactional
    public void cancelOrder(Long ownerId, ActorRole role, Long requestId, CancelResolve req) {
        ChangeRequest r = lockOpen(ownerId, role, requestId, ChangeRequestCategory.ORDER_CHANGE);
        Long orderId = targetOf(r, req.targetId());
        OrderChange change = orderChangeService.cancel(ownerId, orderId, "직원의 수정 요청 #" + requestId + "으로 점주가 취소");
        finish(ownerId, r, orderId, "발주 #" + orderId + " 주문을 취소했습니다"
                + (change.paid() ? " (예치금 " + number(-change.difference()) + "원 환불)" : ""), req.message());
    }

    /** 연차 날짜·종류를 바꾼다. 바꾸면 승인된 연차가 된다 */
    @Transactional
    public void resolveLeave(Long ownerId, ActorRole role, Long requestId, LeaveResolve req) {
        ChangeRequest r = lockOpen(ownerId, role, requestId, ChangeRequestCategory.LEAVE_CHANGE);
        Long leaveId = targetOf(r, req.targetId());
        AnnualLeave leave = annualLeaveService.changeByOwner(ownerId, leaveId, req.startDate(), req.endDate(), req.type());
        requireRequesterLeave(r, leave);
        finish(ownerId, r, leaveId, "신청한 날짜를 " + period(leave) + " " + leave.getType().getDescription() + "로 바꾸고 승인했습니다", req.message());
    }

    @Transactional
    public void cancelLeave(Long ownerId, ActorRole role, Long requestId, CancelResolve req) {
        ChangeRequest r = lockOpen(ownerId, role, requestId, ChangeRequestCategory.LEAVE_CHANGE);
        Long leaveId = targetOf(r, req.targetId());
        AnnualLeave leave = annualLeaveService.cancelByOwner(ownerId, leaveId);
        requireRequesterLeave(r, leave);
        finish(ownerId, r, leaveId, period(leave) + " " + leave.getType().getDescription() + "를 취소했습니다", req.message());
    }

    /** 요청한 직원의 이름·연락처를 고친다. 사진과 입사일은 그대로 둔다 */
    @Transactional
    public void resolveProfile(Long ownerId, ActorRole role, Long requestId, ProfileResolve req) {
        ChangeRequest r = lockOpen(ownerId, role, requestId, ChangeRequestCategory.PROFILE_CHANGE);
        User employee = r.getRequester();
        boolean nameChanged = !req.name().trim().equals(employee.getName());
        boolean phoneChanged = !req.phone().trim().equals(employee.getPhone());
        if (!nameChanged && !phoneChanged) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_TARGET, "바꾼 내용이 없습니다. 이름이나 연락처를 고쳐 주세요.");
        }
        userManageService.updateBasicInfoByOwner(ownerId, employee.getId(),
                new UserDetailDto.BasicInfoRequest(req.name(), req.phone(), employee.getProfileImageUrl(), employee.getHireDate()));
        finish(ownerId, r, null, (nameChanged && phoneChanged ? "이름과 연락처를" : nameChanged ? "이름을" : "연락처를") + " 고쳤습니다", req.message());
    }

    /** 처리할 요청을 잠근다: 우리 매장이 받은, 그 종류의, 아직 끝나지 않은 요청 */
    private ChangeRequest lockOpen(Long ownerId, ActorRole role, Long requestId, ChangeRequestCategory category) {
        ChangeRequest r = requestRepository.findByIdWithLock(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        changeRequestService.requireHandler(ownerId, role, r);
        if (r.getStatus().isFinished()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 처리가 끝난 요청입니다.");
        }
        if (r.getCategory() != category) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS, "이 요청은 '" + r.getCategory().getLabel() + "' 요청입니다.");
        }
        return r;
    }

    /** 요청에 적힌 대상이 먼저다. 없을 때만 점주가 고른 대상을 쓴다 */
    private static Long targetOf(ChangeRequest r, Long chosen) {
        Long id = linkedTarget(r) != null ? linkedTarget(r) : chosen;
        if (id == null) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_TARGET, "어느 것을 고칠지 골라 주세요.");
        }
        return id;
    }

    private static Long linkedTarget(ChangeRequest r) {
        return r.getRefType() == r.getCategory().targetType() ? r.getRefId() : null;
    }

    private static void requireRequesterLeave(ChangeRequest r, AnnualLeave leave) {
        if (!leave.getUser().getId().equals(r.getRequester().getId())) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_TARGET, "요청한 직원의 연차만 바꿀 수 있습니다.");
        }
    }

    /** 무엇을 고쳤는지 처리 기록에 남기고 요청을 완료한다. 답변을 비웠으면 고친 내용이 답변이 된다 */
    private void finish(Long ownerId, ChangeRequest r, Long targetId, String what, String message) {
        User owner = loadUser(ownerId);
        if (targetId != null && linkedTarget(r) == null) {
            ChangeRequestRefType type = r.getCategory().targetType();
            r.linkTarget(type, targetId, changeRequestService.resolveRefLabel(r.getStore().getId(), type, targetId));
        }
        if (StringUtils.hasText(message)) {
            r.addLog(owner, what);
        }
        String answer = StringUtils.hasText(message) ? message.trim() : what;
        r.changeStatus(owner, ChangeRequestStatus.DONE, answer.length() > MAX_MESSAGE ? answer.substring(0, MAX_MESSAGE) : answer);
        notices.statusToRequester(r, ownerId);
        log.info("[수정 요청] 점주가 상세에서 처리: id={}, category={}, targetId={}, by={}", r.getId(), r.getCategory(), targetId, ownerId);
    }

    private static String period(AnnualLeave l) {
        return l.getStartDate().equals(l.getEndDate()) ? l.getStartDate().toString() : l.getStartDate() + " ~ " + l.getEndDate();
    }

    private static String number(long value) {
        return String.format("%,d", value);
    }

    private User loadUser(Long userId) {
        return userRepository.findById(userId).orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
    }
}
