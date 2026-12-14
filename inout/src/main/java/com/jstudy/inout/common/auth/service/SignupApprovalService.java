package com.jstudy.inout.common.auth.service;

import com.jstudy.inout.common.auth.dto.SignupApprovalDto;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.SignupRole;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.event.SignupMailEvent;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본사 [인사 → 가입 승인].
 *
 * <p>이메일이나 소셜 계정으로 가입한 사람은 모두 '직원 권한 · 매장 없음 · 가입 승인 대기'다. 가입할 때 고른 역할과 근무할 매장은
 * 신청 내용일 뿐이고(승인 화면에 미리 골라져 나온다), 본사가 여기서
 * 역할(직원/점주), 소속 매장, 재직 상태(재직/휴직)를 정해 승인해야 로그인할 수 있다.
 * 반려하면 가입 신청을 지운다 (아직 아무 업무 기록이 없는 계정이라 지워도 남는 것이 없다).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SignupApprovalService {

    private final UserRepository userRepository;
    private final StoreRepository storeRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final ApplicationEventPublisher eventPublisher;

    /** 승인 대기 중인 가입 신청, 먼저 신청한 순 */
    public List<SignupApprovalDto.Pending> getPendingSignups() {
        return userRepository.findAllByStatusAndDeletedFalseOrderByIdAsc(UserStatus.PENDING).stream()
                .map(SignupApprovalDto.Pending::from)
                .toList();
    }

    /**
     * 승인: 역할·매장·재직 상태를 정한다. 셋 다 검사한 뒤에만 바꾼다.
     * 사용자 행을 잠근 뒤 상태를 다시 보므로 두 관리자가 동시에 눌러도 한 번만 처리된다.
     */
    @Transactional
    public void approve(Long adminId, Long userId, SignupApprovalDto.ApproveRequest request) {
        // 1) 검사
        SignupRole signupRole = SignupRole.fromApi(request.role());
        UserStatus status;
        try {
            status = UserStatus.fromApi(request.status());
        } catch (IllegalArgumentException e) {
            status = null;
        }
        if (status != UserStatus.ACTIVE && status != UserStatus.ON_LEAVE) {
            throw new InoutException(ErrorCode.INVALID_SIGNUP_STATUS);
        }
        Store store = storeRepository.findById(request.storeId())
                .orElseThrow(() -> new InoutException(ErrorCode.STORE_NOT_FOUND));
        Role role = roleRepository.findByRoleName(signupRole.getRoleName())
                .orElseThrow(() -> new InoutException(ErrorCode.ROLE_NOT_FOUND));
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        if (!user.isPendingSignup()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 처리된 가입 신청입니다.");
        }

        // 2) 반영: 가입 때 붙은 '직원' 역할을 지우고 고른 역할 하나만 둔다
        userRoleRepository.deleteByUser(user);
        userRoleRepository.flush();
        userRoleRepository.save(UserRole.builder().user(user).role(role).build());
        user.approveSignup(status, store, signupRole == SignupRole.EMPLOYEE ? request.hireDate() : null);

        eventPublisher.publishEvent(new SignupMailEvent(user.getEmail(), user.getName(),
                "[INOUT] 가입이 승인되었습니다",
                user.getName() + " 님, 가입이 승인되었습니다.<br>소속: " + store.getName() + " · 역할: " + signupRole.getLabel()
                        + (status == UserStatus.ON_LEAVE ? "<br>현재 휴직 상태로 등록되어, 복직 처리 후 로그인할 수 있습니다." : "<br>지금 로그인할 수 있습니다.")));
        log.info("[가입 승인] userId={}, role={}, storeId={}, status={}, admin={}", userId, signupRole, store.getId(), status, adminId);
    }

    /** 반려: 사유를 메일로 알리고 가입 신청(계정)을 지운다. 같은 이메일로 다시 가입할 수 있다. */
    @Transactional
    public void reject(Long adminId, Long userId, String reason) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new InoutException(ErrorCode.REJECT_REASON_REQUIRED);
        }
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        if (!user.isPendingSignup()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 처리된 가입 신청입니다.");
        }
        eventPublisher.publishEvent(new SignupMailEvent(user.getEmail(), user.getName(),
                "[INOUT] 가입 신청이 반려되었습니다",
                user.getName() + " 님, 가입 신청이 반려되었습니다.<br>사유: " + trimmed));
        userRoleRepository.deleteByUser(user);
        userRepository.delete(user);
        log.info("[가입 반려] userId={}, admin={}", userId, adminId);
    }
}
