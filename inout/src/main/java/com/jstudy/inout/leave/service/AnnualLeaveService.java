package com.jstudy.inout.leave.service;

import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.leave.repository.AnnualLeaveRepository;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnnualLeaveService {

    /** 연간 기본 부여 일수 (승인 사용분 차감 기준) */
    public static final int DEFAULT_ANNUAL_LEAVE_DAYS = 15;

    private final AnnualLeaveRepository annualLeaveRepository;
    private final UserRepository userRepository;
    private final Notifier notifier;

    @Transactional
    public Long submitLeave(Long userId, AnnualLeaveDto.CreateRequest request) {
        requireSubmittable(request.getStartDate(), request.getEndDate(), request.getType());

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));

        boolean overlapping = annualLeaveRepository.existsOverlapping(
                userId, request.getStartDate(), request.getEndDate(), null);
        if (overlapping) {
            throw new InoutException(ErrorCode.LEAVE_PERIOD_OVERLAP);
        }

        AnnualLeave leave = AnnualLeave.builder()
                .user(user)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .type(request.getType())
                .reason(request.getReason())
                .build();

        Long leaveId = annualLeaveRepository.save(leave).getId();
        if (user.getStore() != null) {
            notifier.send(NotificationType.LEAVE_REQUESTED, user.getName() + " 님의 연차 신청이 도착했습니다",
                    request.getStartDate() + " ~ " + request.getEndDate(), userId,
                    Target.storeOwners(user.getStore().getId(), "/owner/leaves"));
        }
        return leaveId;
    }

    public Page<AnnualLeaveDto.ListItem> getMyLeaveList(Long userId, Pageable pageable) {
        return annualLeaveRepository.findByUserIdWithUser(userId, pageable).map(AnnualLeaveDto::toListItem);
    }

    public AnnualLeaveDto.DetailResponse getMyLeaveDetail(Long userId, Long leaveId) {
        AnnualLeave leave = annualLeaveRepository.findByIdWithUser(leaveId)
                .orElseThrow(() -> new InoutException(ErrorCode.LEAVE_NOT_FOUND));

        if (!leave.getUser().getId().equals(userId)) {
            throw new InoutException(ErrorCode.NOT_OWNER, "본인의 연차 신청만 조회할 수 있습니다.");
        }

        return AnnualLeaveDto.toDetail(leave);
    }

    /** 목록 조건. 비어 있으면(null) 그 조건을 쓰지 않는다. keyword는 직원 이름의 일부 */
    public record Filter(LeaveStatus status, LeaveType type, String keyword) {
        public Filter {
            keyword = StringUtils.hasText(keyword) ? keyword.trim() : null;
        }
    }

    /** 본사 연차 현황: 모든 매장. storeId는 연차를 쓴 매장이고, 항목마다 그 매장 이름이 함께 온다 */
    public Page<AnnualLeaveDto.ListItem> getLeaveListForHq(Long storeId, Filter f, Pageable pageable) {
        return annualLeaveRepository.findForHq(storeId, f.status(), f.type(), f.keyword(), pageable)
                .map(AnnualLeaveDto::toListItem);
    }

    public AnnualLeaveDto.DetailResponse getLeaveDetail(Long leaveId) {
        AnnualLeave leave = annualLeaveRepository.findByIdWithUser(leaveId)
                .orElseThrow(() -> new InoutException(ErrorCode.LEAVE_NOT_FOUND));
        return AnnualLeaveDto.toDetail(leave);
    }

    public Page<AnnualLeaveDto.ListItem> getLeaveListByStore(Long storeId, Filter f, Pageable pageable) {
        return annualLeaveRepository.findForOwner(storeId, f.status(), f.type(), f.keyword(), pageable)
                .map(AnnualLeaveDto::toListItem);
    }

    public AnnualLeaveDto.DetailResponse getLeaveDetailByStore(Long storeId, Long leaveId) {
        AnnualLeave leave = annualLeaveRepository.findByIdWithUser(leaveId)
                .orElseThrow(() -> new InoutException(ErrorCode.LEAVE_NOT_FOUND));
        assertSameStore(storeId, leave.getUser());
        return AnnualLeaveDto.toDetail(leave);
    }

    @Transactional
    public AnnualLeaveDto.DetailResponse processLeave(
            Long leaveId, Long processorId, AnnualLeaveDto.ProcessRequest request) {

        User processor = loadProcessor(processorId);
        AnnualLeave leave = lockForProcessor(processor, leaveId);

        if (!leave.getStatus().isProcessable()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 처리된 연차 신청입니다.");
        }

        LeaveStatus newStatus = request.getStatus();

        if (newStatus == LeaveStatus.REJECTED) {
            if (!StringUtils.hasText(request.getRejectReason())) {
                throw new InoutException(ErrorCode.REJECT_REASON_REQUIRED);
            }
            leave.reject(processor, request.getRejectReason().trim());
        } else if (newStatus == LeaveStatus.APPROVED) {
            leave.approve(processor);
        } else if (newStatus == LeaveStatus.HOLD) {
            // 보류도 반려처럼 사유를 받는다: 직원이 왜 기다려야 하는지 알 수 있게
            if (!StringUtils.hasText(request.getHoldReason())) {
                throw new InoutException(ErrorCode.HOLD_REASON_REQUIRED);
            }
            leave.hold(processor, request.getHoldReason().trim());
        } else {
            throw new InoutException(ErrorCode.INVALID_LEAVE_STATUS);
        }

        String result = newStatus == LeaveStatus.APPROVED ? "승인" : newStatus == LeaveStatus.REJECTED ? "반려" : "보류";
        String why = newStatus == LeaveStatus.REJECTED ? leave.getRejectReason()
                : newStatus == LeaveStatus.HOLD ? leave.getHoldReason() : null;
        notifier.send(NotificationType.LEAVE_DECIDED, "연차 신청이 " + result + "되었습니다",
                leave.getStartDate() + " ~ " + leave.getEndDate() + (why != null ? " · 사유: " + why : ""), processorId,
                Target.user(leave.getUser().getId(), "/emp/leaves"));
        return AnnualLeaveDto.toDetail(leave);
    }

    /**
     * 점주가 직원의 요청으로 날짜·종류를 바꾼다. 이미 승인한 연차도 된다. 바꾸면 승인된 연차가 된다.
     * 알림은 보내지 않는다 (수정 요청의 처리 결과 알림이 간다).
     */
    @Transactional
    public AnnualLeave changeByOwner(Long ownerId, Long leaveId, LocalDate startDate, LocalDate endDate, LeaveType type) {
        User owner = loadProcessor(ownerId);
        AnnualLeave leave = lockForProcessor(owner, leaveId);
        requireOpen(leave);
        requirePeriod(startDate, endDate, type);
        if (startDate.equals(leave.getStartDate()) && endDate.equals(leave.getEndDate()) && type == leave.getType()) {
            throw new InoutException(ErrorCode.INVALID_LEAVE_PERIOD, "바꾼 내용이 없습니다. 날짜나 종류를 바꿔 주세요.");
        }
        if (annualLeaveRepository.existsOverlapping(leave.getUser().getId(), startDate, endDate, leaveId)) {
            throw new InoutException(ErrorCode.LEAVE_PERIOD_OVERLAP, "이 직원이 신청한 다른 연차와 날짜가 겹칩니다.");
        }
        leave.changePeriod(owner, startDate, endDate, type);
        return leave;
    }

    /** 점주가 직원의 요청으로 연차를 취소한다. 승인한 연차면 잔여 연차가 그만큼 돌아온다 */
    @Transactional
    public AnnualLeave cancelByOwner(Long ownerId, Long leaveId) {
        User owner = loadProcessor(ownerId);
        AnnualLeave leave = lockForProcessor(owner, leaveId);
        requireOpen(leave);
        leave.cancel(owner);
        return leave;
    }

    private static void requireOpen(AnnualLeave leave) {
        if (leave.getStatus().isClosed()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 반려했거나 취소한 연차입니다.");
        }
    }

    private User loadProcessor(Long processorId) {
        User processor = userRepository.findById(processorId)
                .orElseThrow(() -> new InoutException(ErrorCode.PROCESSOR_NOT_FOUND));
        if (processor.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED, "소속 매장이 없는 계정은 연차를 처리할 수 없습니다.");
        }
        return processor;
    }

    private AnnualLeave lockForProcessor(User processor, Long leaveId) {
        AnnualLeave leave = annualLeaveRepository.findByIdWithLock(leaveId)
                .orElseThrow(() -> new InoutException(ErrorCode.LEAVE_NOT_FOUND));
        assertSameStore(processor.getStore().getId(), leave.getUser());
        return leave;
    }

    /**
     * 잔여 연차 = 기본 부여(15일) − 승인된 사용 일수.
     * 반차는 0.5일이다. 반올림하면 반차를 한 번 써도 15일로 보이므로 그대로 돌려준다.
     */
    public double getRemainingLeaveDays(Long userId) {
        List<AnnualLeave> approved = annualLeaveRepository.findByUserIdAndStatus(userId, LeaveStatus.APPROVED);
        double used = approved.stream().mapToDouble(this::toUsedDays).sum();
        return Math.max(0, DEFAULT_ANNUAL_LEAVE_DAYS - used);
    }

    /** 직원이 신청할 수 있는 날짜인지 확인한다. 병가는 아픈 뒤에 신청하기도 해서 지난 날짜도 받는다 */
    public static void requireSubmittable(LocalDate startDate, LocalDate endDate, LeaveType type) {
        requirePeriod(startDate, endDate, type);
        if (type != LeaveType.SICK && startDate.isBefore(LocalDate.now())) {
            throw new InoutException(ErrorCode.INVALID_LEAVE_PERIOD, "지난 날짜는 병가만 신청할 수 있습니다. 날짜를 다시 골라 주세요.");
        }
    }

    private static void requirePeriod(LocalDate startDate, LocalDate endDate, LeaveType type) {
        if (startDate.isAfter(endDate)) {
            throw new InoutException(ErrorCode.INVALID_LEAVE_PERIOD);
        }
        if (type == LeaveType.HALF_DAY && !startDate.equals(endDate)) {
            throw new InoutException(ErrorCode.INVALID_LEAVE_PERIOD, "반차는 하루만 고를 수 있습니다.");
        }
    }

    private double toUsedDays(AnnualLeave leave) {
        if (leave.getType() == LeaveType.HALF_DAY) {
            return 0.5d;
        }
        long days = ChronoUnit.DAYS.between(leave.getStartDate(), leave.getEndDate()) + 1;
        return Math.max(days, 0);
    }

    private void assertSameStore(Long ownerStoreId, User targetUser) {
        if (targetUser.getStore() == null || !ownerStoreId.equals(targetUser.getStore().getId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN, "다른 매장 직원의 연차에 접근할 수 없습니다.");
        }
    }
}
