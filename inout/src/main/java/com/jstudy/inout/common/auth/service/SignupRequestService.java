package com.jstudy.inout.common.auth.service;

import java.time.LocalDate;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.SignupRole;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.event.SignupMailEvent;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 가입 신청 접수. 이메일 가입과 소셜 가입이 함께 쓴다.
 *
 * <p>누구든 '직원 권한 · 매장 없음 · 가입 승인 대기'가 되고, 고른 역할·매장은 신청 내용으로만 남는다.
 * 실제 역할·매장·재직 상태는 본사가 [인사 → 가입 승인]에서 정한다 ({@link SignupApprovalService}).
 */
@Service
@RequiredArgsConstructor
public class SignupRequestService {

    private static final String PENDING_ROLE = "ROLE_EMPLOYEE";

    private final UserRepository userRepository;
    private final StoreRepository storeRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Notifier notifier;

    /** 가입자가 고른 역할과 근무할 매장 (아직 정해지지 않았으면 store = null), 입사일 (직원만) */
    public record Choice(SignupRole role, Store store, LocalDate hireDate) {
    }

    /** 고른 값 검사. 매장이 없거나 본사 사무실이면 STORE_NOT_FOUND, 역할이 이상하면 INVALID_SIGNUP_ROLE, 직원인데 입사일이 없으면 HIRE_DATE_REQUIRED */
    @Transactional(readOnly = true)
    public Choice resolve(String role, Long storeId, LocalDate hireDate) {
        SignupRole signupRole = SignupRole.fromApi(role);
        boolean employee = signupRole == SignupRole.EMPLOYEE;
        if (employee && hireDate == null) {
            throw new InoutException(ErrorCode.HIRE_DATE_REQUIRED);
        }
        Store store = storeId == null ? null
                : storeRepository.findById(storeId)
                        .filter(s -> !s.isHeadquarters())
                        .orElseThrow(() -> new InoutException(ErrorCode.STORE_NOT_FOUND));
        return new Choice(signupRole, store, employee ? hireDate : null);
    }

    /** 승인 대기로 접수하고 본인에게 메일, 본사에 알림을 보낸다 */
    @Transactional
    public void submit(User user, Choice choice) {
        Role pendingRole = roleRepository.findByRoleName(PENDING_ROLE)
                .orElseThrow(() -> new InoutException(ErrorCode.ROLE_NOT_FOUND, "기본 권한 정보를 찾을 수 없습니다."));

        user.requestSignup(choice.store(), choice.role(), choice.hireDate(), LocalDateTime.now());
        userRepository.save(user);
        // 소셜 가입의 임시 역할(ROLE_GUEST)을 지우고 승인 대기용 역할 하나만 둔다
        userRoleRepository.deleteByUser(user);
        userRoleRepository.flush();
        userRoleRepository.save(UserRole.builder().user(user).role(pendingRole).build());

        // 메일은 커밋된 뒤 따로 보낸다 (트랜잭션 안에서 동기로 보내지 않는다 — CLAUDE.md)
        eventPublisher.publishEvent(new SignupMailEvent(user.getEmail(), user.getName(),
                "[INOUT] 가입 신청이 접수되었습니다",
                user.getName() + " 님, 가입 신청이 접수되었습니다.<br>본사에서 소속 매장과 역할을 정해 승인하면 로그인할 수 있습니다."));
        notifier.send(NotificationType.SIGNUP_REQUESTED, "새 가입 신청이 들어왔습니다",
                user.getName() + " (" + user.getEmail() + ") · " + choice.role().getLabel() + " · "
                        + (choice.store() == null ? "매장 미정" : choice.store().getName()),
                user.getId(), Target.admins("/admin/signups"));
    }
}
