package com.jstudy.inout.payment.service;

import com.jstudy.inout.payment.entity.DepositSource;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.payment.dto.ChargeDto;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.entity.ChargeRequest;
import com.jstudy.inout.payment.entity.ChargeStatus;
import com.jstudy.inout.payment.repository.ChargeRequestRepository;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.entity.DepositAccount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChargeService {

    private final ChargeRequestRepository chargeRequestRepository;
    private final UserRepository userRepository;
    private final DepositService depositService;
    private final ChangeRequestService changeRequestService;
    private final DepositChargeLinkGuard linkGuard;
    private final DepositAccountRepository depositAccountRepository;
    private final Notifier notifier;

    private static final int MAX_REASON_LENGTH = 500;
    /** 조정 승인 금액 상한 (오타로 0이 하나 더 붙는 것을 막는다) */
    static final long MAX_APPROVED_AMOUNT = 100_000_000L;

    /**
     * 점주의 예치금 충전 신청. 본사가 보고 판단할 수 있게 사유를 꼭 받는다.
     * 직원의 예치금 충전 요청에서 시작했으면(changeRequestId) 그 요청을 '처리 중'으로 바꾸고 연결해 둔다.
     */
    @Transactional
    public void requestCharge(Long userId, Long amount, String reason, Long changeRequestId) {
        if (amount == null || amount <= 0) {
            throw new InoutException(ErrorCode.INVALID_AMOUNT, "충전 금액은 0보다 커야 합니다.");
        }
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new InoutException(ErrorCode.CHARGE_REASON_REQUIRED);
        }
        if (trimmed.length() > MAX_REASON_LENGTH) {
            throw new InoutException(ErrorCode.CHARGE_REASON_REQUIRED, "충전 사유는 500자 이하로 입력해 주세요.");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        if (changeRequestId != null) {
            linkGuard.lockAndRequireFree(userId, changeRequestId, null);   // 같은 요청에 다른 충전이 이미 연결돼 있으면 막는다
            changeRequestService.markDepositChargeRequested(userId, changeRequestId, amount);
        }

        ChargeRequest saved = chargeRequestRepository.save(ChargeRequest.builder()
                .requestUser(user)
                .amount(amount)
                .reason(trimmed)
                .changeRequestId(changeRequestId)
                .build());
        log.info("[충전 요청] 신청: id={}, {}원", saved.getId(), amount);

        // 본사 관리자 모두에게 알림 — 누르면 그 신청의 상세(승인·반려 화면)로 간다. 저장은 커밋 뒤 따로 (Notifier)
        String storeName = user.getStore() != null ? user.getStore().getName() : user.getName();
        notifier.send(NotificationType.DEPOSIT_CHARGE_REQUESTED,
                storeName + " 예치금 충전 신청이 들어왔습니다",
                String.format("%,d", amount) + "원 · 사유: " + trimmed, userId,
                Target.admins("/admin/deposit/charges/" + saved.getId()));
    }

    /** 신청 금액 그대로 승인 */
    @Transactional
    public void approveCharge(Long adminId, Long chargeRequestId) {
        approveCharge(adminId, chargeRequestId, null, null);
    }

    /**
     * 승인. approvedAmount가 null이면 신청 금액 그대로, 다르면 조건부 승인(금액 조정)이며 조정 사유가 필요하다.
     * 신청 행을 잠근 뒤 상태를 확인하므로 두 관리자가 동시에 눌러도 한 번만 지급된다.
     */
    @Transactional
    public void approveCharge(Long adminId, Long chargeRequestId, Long approvedAmount, String adjustReason) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));

        ChargeRequest request = chargeRequestRepository.findByIdForUpdate(chargeRequestId)
                .orElseThrow(() -> new InoutException(ErrorCode.REQUEST_NOT_FOUND));

        if (request.getStatus() != ChargeStatus.PENDING) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED);
        }

        // 1) 검사: 금액은 1원 이상·상한 이하, 신청 금액과 다르면 조정 사유 필수
        long amount = approvedAmount != null ? approvedAmount : request.getAmount();
        if (amount <= 0 || amount > MAX_APPROVED_AMOUNT) {
            throw new InoutException(ErrorCode.INVALID_AMOUNT,
                    "승인 금액은 1원 이상 " + String.format("%,d", MAX_APPROVED_AMOUNT) + "원 이하로 입력해 주세요.");
        }
        boolean adjusted = amount != request.getAmount();
        String reason = adjustReason == null ? "" : adjustReason.trim();
        if (adjusted && reason.isEmpty()) {
            throw new InoutException(ErrorCode.ADJUST_REASON_REQUIRED);
        }
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new InoutException(ErrorCode.ADJUST_REASON_REQUIRED, "조정 사유는 500자 이하로 입력해 주세요.");
        }

        // 2) 반영
        request.approve(admin, amount, adjusted ? reason : null);
        log.info("[충전 요청] 승인: id={}, 신청={}원, 승인={}원, 조정={}", request.getId(), request.getAmount(), amount, adjusted);

        String description = "예치금 충전 요청 승인 (요청번호: " + request.getId() + ")"
                + (adjusted ? " — 신청 " + String.format("%,d", request.getAmount()) + "원 → 승인 " + String.format("%,d", amount) + "원" : "");
        // 신청한 때의 매장에 넣는다 (예전 신청은 매장이 비어 있어 신청한 점주의 지금 매장)
        if (request.getStore() != null) {
            depositService.chargeStore(request.getStore(), request.getRequestUser().getId(), adminId,
                    firstRequesterId(request), amount, description, DepositSource.chargeRequest(request.getId()));
        } else {
            depositService.chargeDeposit(request.getRequestUser().getId(), adminId, firstRequesterId(request),
                    DepositDto.ChargeRequest.builder().amount(amount).description(description).build(),
                    DepositSource.chargeRequest(request.getId()));
        }

        String summary = adjusted
                ? "본사가 신청 " + String.format("%,d", request.getAmount()) + "원을 " + String.format("%,d", amount)
                        + "원으로 조정해 승인했습니다. 사유: " + reason
                : "본사가 " + String.format("%,d", amount) + "원 충전을 승인했습니다.";
        if (request.getChangeRequestId() != null) {
            changeRequestService.closeDepositCharge(request.getChangeRequestId(), adminId, true,
                    summary + " 매장 예치금에 반영되었습니다.");
        }
        notifier.send(NotificationType.DEPOSIT_CHARGE_DECIDED,
                adjusted ? "예치금 충전이 조정 승인되었습니다" : "예치금 충전이 승인되었습니다",
                summary, adminId, Target.user(request.getRequestUser().getId(), "/owner/deposit"));
    }

    /** 처음 요청한 사람: 직원의 충전 요청에서 시작했으면 그 직원, 아니면 신청한 점주 */
    private Long firstRequesterId(ChargeRequest request) {
        Long ownerId = request.getRequestUser().getId();
        return request.getChangeRequestId() == null ? ownerId
                : changeRequestService.findRequesterId(request.getChangeRequestId()).orElse(ownerId);
    }

    @Transactional
    public void rejectCharge(Long adminId, Long chargeRequestId, String reason) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));

        ChargeRequest request = chargeRequestRepository.findByIdForUpdate(chargeRequestId)
                .orElseThrow(() -> new InoutException(ErrorCode.REQUEST_NOT_FOUND));

        if (request.getStatus() != ChargeStatus.PENDING) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED);
        }

        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new InoutException(ErrorCode.REJECT_REASON_REQUIRED);
        }
        request.reject(admin, trimmed);
        log.info("[충전 요청] 반려: id={}, 신청={}원", request.getId(), request.getAmount());

        if (request.getChangeRequestId() != null) {
            changeRequestService.closeDepositCharge(request.getChangeRequestId(), adminId, false,
                    "본사가 충전 신청을 반려했습니다. 사유: " + trimmed);
        }
        notifier.send(NotificationType.DEPOSIT_CHARGE_DECIDED, "예치금 충전 신청이 반려되었습니다",
                String.format("%,d", request.getAmount()) + "원 · 사유: " + trimmed, adminId,
                Target.user(request.getRequestUser().getId(), "/owner/deposit"));
    }

    /**
     * 본사 충전 신청 상세: 신청 내용 + 그 매장의 지금 예치금 잔액 + 같은 매장의 최근 충전 신청 5건.
     * 승인 전에 "승인하면 잔액이 얼마가 되는지", "최근에 얼마나 자주 신청했는지"를 보고 판단하게 한다.
     */
    @Transactional(readOnly = true)
    public ChargeDto.Detail getChargeDetail(Long chargeRequestId) {
        ChargeRequest request = chargeRequestRepository.findById(chargeRequestId)
                .orElseThrow(() -> new InoutException(ErrorCode.REQUEST_NOT_FOUND));
        User requester = request.getRequestUser();
        Long balance = null;
        List<ChargeDto.Response> recent = List.of();
        if (requester.getStore() != null) {
            Long storeId = requester.getStore().getId();
            balance = depositAccountRepository.findByStoreId(storeId).map(DepositAccount::getBalance).orElse(0L);
            recent = chargeRequestRepository.findRecentByStore(storeId).stream()
                    .filter(c -> !c.getId().equals(request.getId()))
                    .limit(5)
                    .map(ChargeDto.Response::from)
                    .toList();
        }
        return ChargeDto.Detail.builder()
                .charge(ChargeDto.Response.from(request))
                .currentBalance(balance)
                .maxApprovedAmount(MAX_APPROVED_AMOUNT)
                .recentCharges(recent)
                .build();
    }

    @Transactional(readOnly = true)
    public List<ChargeDto.Response> getMyChargeRequests(Long userId) {
        return chargeRequestRepository.findAllByRequestUser_IdOrderByRequestDateDesc(userId)
                .stream()
                .map(ChargeDto.Response::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ChargeDto.Response> getPendingChargeRequests() {
        return chargeRequestRepository.findAllByStatusOrderByRequestDateDesc(ChargeStatus.PENDING)
                .stream()
                .map(ChargeDto.Response::from)
                .toList();
    }  
}