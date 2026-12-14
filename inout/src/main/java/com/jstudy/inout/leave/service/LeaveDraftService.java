package com.jstudy.inout.leave.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.dto.LeaveDraftResponse;
import com.jstudy.inout.leave.entity.LeaveDraft;
import com.jstudy.inout.leave.repository.LeaveDraftRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 연차 신청서 임시저장. 저장만으로는 점주에게 알리지 않고 날짜도 차지하지 않는다.
 * 신청은 AnnualLeaveService.submitLeave에 맡긴다. 검사와 점주 알림이 바로 신청할 때와 같다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LeaveDraftService {

    /** 목록을 나눠 보여 주지 않으므로 한 사람이 쌓아 둘 수 있는 수를 정해 둔다 */
    static final int MAX_DRAFTS = 20;

    private final LeaveDraftRepository leaveDraftRepository;
    private final UserRepository userRepository;
    private final AnnualLeaveService annualLeaveService;

    @Transactional
    public Long save(Long userId, AnnualLeaveDto.CreateRequest request) {
        requirePeriod(request);
        if (leaveDraftRepository.countByUserId(userId) >= MAX_DRAFTS) {
            throw new InoutException(ErrorCode.LEAVE_DRAFT_LIMIT);
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        return leaveDraftRepository.save(new LeaveDraft(user, request.getStartDate(), request.getEndDate(),
                request.getType(), request.getReason())).getId();
    }

    public List<LeaveDraftResponse> getMyDrafts(Long userId) {
        return leaveDraftRepository.findByUserIdOrderByUpdatedAtDescIdDesc(userId).stream().map(LeaveDraftResponse::from).toList();
    }

    public LeaveDraftResponse getMyDraft(Long userId, Long draftId) {
        return LeaveDraftResponse.from(find(userId, draftId));
    }

    @Transactional
    public void update(Long userId, Long draftId, AnnualLeaveDto.CreateRequest request) {
        requirePeriod(request);
        find(userId, draftId).change(request.getStartDate(), request.getEndDate(), request.getType(), request.getReason());
    }

    @Transactional
    public void delete(Long userId, Long draftId) {
        leaveDraftRepository.delete(find(userId, draftId));
    }

    /** 저장해 둔 내용으로 신청하고 임시저장은 지운다. 날짜가 겹치는 등 신청이 안 되면 임시저장은 그대로 남는다 */
    @Transactional
    public Long submit(Long userId, Long draftId) {
        LeaveDraft draft = leaveDraftRepository.findMineWithLock(draftId, userId)
                .orElseThrow(() -> new InoutException(ErrorCode.LEAVE_DRAFT_NOT_FOUND));
        Long leaveId = annualLeaveService.submitLeave(userId, AnnualLeaveDto.CreateRequest.builder()
                .startDate(draft.getStartDate())
                .endDate(draft.getEndDate())
                .type(draft.getType())
                .reason(draft.getReason())
                .build());
        leaveDraftRepository.delete(draft);
        return leaveId;
    }

    private LeaveDraft find(Long userId, Long draftId) {
        return leaveDraftRepository.findByIdAndUserId(draftId, userId)
                .orElseThrow(() -> new InoutException(ErrorCode.LEAVE_DRAFT_NOT_FOUND));
    }

    private static void requirePeriod(AnnualLeaveDto.CreateRequest request) {
        if (request.getStartDate().isAfter(request.getEndDate())) {
            throw new InoutException(ErrorCode.INVALID_LEAVE_PERIOD);
        }
    }
}
