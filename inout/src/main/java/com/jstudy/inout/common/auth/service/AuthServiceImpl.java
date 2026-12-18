package com.jstudy.inout.common.auth.service;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.jstudy.inout.common.auth.dto.AdminUserDto;
import com.jstudy.inout.common.auth.dto.OwnerUserDto;
import com.jstudy.inout.common.auth.dto.UserInput;
import com.jstudy.inout.common.auth.dto.UserPasswordResetInput;
import com.jstudy.inout.common.auth.dto.UserUpdate;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.exception.UserNotFoundException;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.common.mail.dto.MailTemplate;
import com.jstudy.inout.common.mail.repository.MailTemplateRepository;
import com.jstudy.inout.common.auth.dto.UserProfileResponse;
import com.jstudy.inout.common.auth.dto.UserProfileUpdateRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;

@RequiredArgsConstructor
@Service
@Slf4j
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final MailComponent mailComponent;
    private final MailTemplateRepository mailTemplateRepository;
    private final PasswordEncoder passwordEncoder;
    private final StoreRepository storeRepository;
    private final EmailVerificationService emailVerificationService;
    private final SignupRequestService signupRequestService;

    @Value("${app.server-url:http://localhost:8080}")
    private String serverUrl;

    @Value("${app.mail.from-email:noreply@inout.com}")
    private String fromEmail;

    @Transactional
    @Override
    public void addUser(UserInput userInput) {
        Optional<User> optionalUser = userRepository.findByEmail(userInput.getEmail().trim());
        if (optionalUser.isPresent()) {
            throw new InoutException(ErrorCode.DUPLICATE_EMAIL);
        }
        if (userInput.getConfirmPassword() == null || !userInput.getConfirmPassword().equals(userInput.getPassword())) {
            throw new InoutException(ErrorCode.PASSWORD_MISMATCH);
        }
        SignupRequestService.Choice choice = signupRequestService.resolve(userInput.getRole(), userInput.getStoreId(), userInput.getHireDate());
        emailVerificationService.consume(userInput.getEmail(), userInput.getEmailToken());

        String encryptPassword = passwordEncoder.encode(userInput.getPassword());

        User user = User.builder()
                .email(userInput.getEmail().trim())
                .name(userInput.getName().trim())
                .password(encryptPassword)
                .phone(userInput.getPhone())
                .birthday(userInput.getBirthday())
                .build();
        signupRequestService.submit(user, choice);
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getMyProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException("사용자 정보를 찾을 수 없습니다."));
        return UserProfileResponse.from(user);
    }

    /** 본인 정보 수정: 핸드폰 번호만 바꾼다. 이름·소속 매장은 본사·점주만, 비밀번호는 현재 비밀번호 확인 API로만. */
    @Transactional
    public void updateMyProfile(Long userId, UserProfileUpdateRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException("사용자 정보를 찾을 수 없습니다."));
        user.changePhone(request.getPhone().trim());
    }

    @Transactional
    @Override
    public void resetPassword(UserPasswordResetInput userInput) {
        Optional<User> optionalUser = userRepository.findByEmailAndNameAndPhone(
            userInput.getEmail(), userInput.getName(), userInput.getPhone()
        );

        User user = optionalUser
            .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        String passwordResetKey = UUID.randomUUID().toString();
        user.setPasswordResetInfo(passwordResetKey);
        userRepository.save(user);

        MailTemplate mailTemplate = mailTemplateRepository.findByTemplateId("USER_RESET_PASSWORD")
            .orElseThrow(() -> new InoutException(ErrorCode.MAIL_TEMPLATE_NOT_FOUND));

        String fromEmail = mailTemplate.getSendEmail();
        String fromUserName = mailTemplate.getSendUserName();
        String title = mailTemplate.getTitle().replaceAll("\\{USER_NAME\\}", user.getName());
        String contents = mailTemplate.getContents()
            .replaceAll("\\{USER_NAME\\}", user.getName())
            .replaceAll("\\{SERVER_URL\\}", serverUrl)
            .replaceAll("\\{RESET_PASSWORD_KEY\\}", passwordResetKey);

        mailComponent.send(fromEmail, fromUserName, user.getEmail(), user.getName(), title, contents);
    }

    @Transactional
    public void completePasswordReset(String uuid, String newPassword) {
        User user = userRepository.findByPasswordResetKey(uuid)
                .orElseThrow(() -> new InoutException(ErrorCode.INVALID_LINK));

        // 만료된 링크는 passwordResetLimit이 과거로 남아 있으므로 키를 지우지 않아도 다시 쓸 수 없다.
        // (예외를 던지면 트랜잭션이 롤백되므로 여기서 clear해도 반영되지 않는다)
        if (user.isPasswordResetExpired(LocalDateTime.now())) {
            throw new InoutException(ErrorCode.EXPIRED_LINK);
        }

        user.changePassword(passwordEncoder.encode(newPassword));
        user.clearPasswordResetInfo();
        userRepository.save(user);
        log.info("[회원] 비밀번호 재설정(메일 링크): userId={}", user.getId());
    }

    @Override
    @Transactional
    public void updateUser(Long id, UserUpdate userUpdate) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        Store store = storeRepository.findById(userUpdate.getStoreId())
                .orElseThrow(() -> new InoutException(ErrorCode.STORE_NOT_FOUND));
        user.updateInfo(userUpdate.getPhone(), store);
    }

    @Transactional
    public void loginFailed(String email) {
        userRepository.findByEmail(email).ifPresent(user -> {
            if (user.isLocked()) return;
            user.increaseFailedAttempt();
            if (user.isLocked()) {
                // 비밀번호를 계속 넣어 보는 시도를 알아챌 수 있게, 잠긴 순간은 WARN으로 남긴다
                log.warn("[로그인] 실패 {}회로 계정 잠김: userId={}", user.getLoginFailCount(), user.getId());
            } else {
                log.info("[로그인] 실패 {}회: userId={}", user.getLoginFailCount(), user.getId());
            }
        });
    }

    @Transactional
    public void loginSuccess(String email) {
        userRepository.findByEmail(email).ifPresent(User::resetLoginAttributes);
    }

    @Override
    @Transactional
    public void unlockUser(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        user.resetLoginAttributes();
        log.info("[회원] 잠금 해제(본사): userId={}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminUserDto.ListResponse getAdminUserList(Long storeId, String status, String keyword, Pageable pageable) {
        long total = userRepository.count();
        long active = userRepository.countByStatus(UserStatus.ACTIVE);
        long leave = userRepository.countByStatus(UserStatus.ON_LEAVE);
        long locked = userRepository.countByIsLockedTrue();

        AdminUserDto.Summary summary = AdminUserDto.Summary.builder()
                .total(total).active(active).leave(leave).locked(locked).build();

        UserStatus userStatus = null;
        if (StringUtils.hasText(status)) {
            try {
                userStatus = UserStatus.fromApi(status);
            } catch (IllegalArgumentException e) {
                // ignore invalid filter
            }
        }

        // "#17"이나 로그에 찍힌 그대로 "u=17"을 넣으면 회원 번호로 찾는다. 숫자만 넣으면 지금처럼 연락처로 찾는다
        Long userId = parseUserIdKeyword(keyword);
        String textKeyword = userId != null ? null : keyword;
        Page<User> userPage = userRepository.findAdminUsersByFilters(userId, storeId, userStatus, textKeyword, pageable);

        Page<AdminUserDto.UserListItem> userItems = userPage.map(u -> {
            boolean isAdmin = u.getUserRoles().stream()
                    .anyMatch(ur -> ur.getRole().getRoleName().equals("ROLE_ADMIN"));

            return AdminUserDto.UserListItem.builder()
                    .id(u.getId())
                    .name(u.getName())
                    .email(u.getEmail())
                    .phone(u.getPhone())
                    .profileImageUrl(u.getProfileImageUrl())
                    .storeId(u.getStore() != null ? u.getStore().getId() : null)
                    .storeName(u.getStore() != null ? u.getStore().getName() : UserDisplayNames.NO_STORE_LABEL)
                    .status(u.getStatus())
                    .isLocked(u.isLocked())
                    .isAdmin(isAdmin)
                    .createdAt(u.getCreatedAt())
                    .build();
        });

        return AdminUserDto.ListResponse.builder().summary(summary).users(userItems).build();
    }

    @Override
    @Transactional
    public void updateUserByAdmin(Long actorId, Long userId, AdminUserDto.UpdateRequest request) {
        if (request.getStatus() == null) {
            throw new InoutException(ErrorCode.STATUS_REQUIRED);
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));

        // 관리자가 관리자로 일할 수 없게 되는 변경(권한 빼기·휴직·퇴사)은 두 경우를 막는다.
        // 1) 본인 계정 — 저장하는 순간 본사 화면에서 쫓겨난다
        // 2) 로그인할 수 있는 마지막 관리자 — 아무도 본사 기능을 쓸 수 없게 된다
        boolean wasAdmin = user.getUserRoles().stream()
                .anyMatch(ur -> ur.getRole().getRoleName().equals("ROLE_ADMIN"));
        boolean staysWorkingAdmin = request.isAdmin() && request.getStatus() == UserStatus.ACTIVE;
        if (wasAdmin && !staysWorkingAdmin) {
            if (user.getId().equals(actorId)) {
                throw new InoutException(ErrorCode.SELF_ADMIN_CHANGE_FORBIDDEN);
            }
            boolean wasWorking = user.getStatus() == UserStatus.ACTIVE && !user.isDeleted();
            long workingAdmins = userRoleRepository.countByRoleNameAndUserStatus("ROLE_ADMIN", UserStatus.ACTIVE);
            if (wasWorking && workingAdmins <= 1) {
                throw new InoutException(ErrorCode.LAST_ADMIN_REQUIRED);
            }
        }

        Store store = null;
        if (request.getStoreId() != null) {
            store = storeRepository.findById(request.getStoreId())
                    .orElseThrow(() -> new InoutException(ErrorCode.STORE_NOT_FOUND));
        } else if (request.isAdmin()) {
            store = storeRepository.findHeadquarters().orElse(null); // 본사 관리자는 매장을 고르지 않으면 본사 소속이다
        }
        user.updateStatusAndStore(request.getStatus(), store);

        Role adminRole = roleRepository.findByRoleName("ROLE_ADMIN")
                .orElseThrow(() -> new InoutException(ErrorCode.ROLE_NOT_FOUND, "관리자 권한 정보를 찾을 수 없습니다."));

        boolean hasAdminRole = user.getUserRoles().stream()
                .anyMatch(ur -> ur.getRole().getRoleName().equals("ROLE_ADMIN"));

        if (request.isAdmin() && !hasAdminRole) {
            userRoleRepository.save(UserRole.builder().user(user).role(adminRole).build());
        } else if (!request.isAdmin() && hasAdminRole) {
            UserRole targetRole = user.getUserRoles().stream()
                    .filter(ur -> ur.getRole().getRoleName().equals("ROLE_ADMIN"))
                    .findFirst().orElse(null);
            if (targetRole != null) {
                userRoleRepository.delete(targetRole);
            }
        }
        log.info("[회원] 본사 변경: userId={}, 상태={}, storeId={}, 관리자={}",
                userId, request.getStatus(), store != null ? store.getId() : null, request.isAdmin());
    }

    @Override
    @Transactional
    public void sendPasswordResetMailByAdmin(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        
        UserPasswordResetInput input = new UserPasswordResetInput();
        input.setEmail(user.getEmail());
        input.setName(user.getName());
        input.setPhone(user.getPhone());
        this.resetPassword(input);
    }

    @Override
    @Transactional(readOnly = true)
    public OwnerUserDto.ListResponse getOwnerUserList(Long ownerUserId, String status, String keyword, Pageable pageable) {
        User owner = requireOwnerWithStore(ownerUserId);

        UserStatus userStatus = parseUserStatus(status);
        Page<User> userPage = userRepository.findOwnerUsersByFilters(owner.getStore().getId(), userStatus, keyword, pageable);

        long total = userRepository.countByStore_IdAndStatusNot(owner.getStore().getId(), UserStatus.RESIGNED);
        long active = userPage.getContent().stream().filter(u -> u.getStatus() == UserStatus.ACTIVE).count();
        long leave = userPage.getContent().stream().filter(u -> u.getStatus() == UserStatus.ON_LEAVE).count();
        long resigned = userPage.getContent().stream().filter(u -> u.getStatus() == UserStatus.RESIGNED).count();
        long locked = userRepository.countByStore_IdAndIsLockedTrueAndStatusNot(
                owner.getStore().getId(), UserStatus.RESIGNED);

        OwnerUserDto.Summary summary = OwnerUserDto.Summary.builder()
                .total(total)
                .active(active)
                .leave(leave)
                .resigned(resigned)
                .locked(locked)
                .build();

        Page<OwnerUserDto.UserListItem> users = userPage.map(u -> OwnerUserDto.UserListItem.builder()
                .id(u.getId())
                .name(u.getName())
                .email(u.getEmail())
                .phone(u.getPhone())
                    .profileImageUrl(u.getProfileImageUrl())
                .storeId(u.getStore() != null ? u.getStore().getId() : null)
                .storeName(u.getStore() != null ? u.getStore().getName() : UserDisplayNames.NO_STORE_LABEL)
                .status(u.getStatus())
                .isLocked(u.isLocked())
                .roleName(resolvePrimaryRoleName(u))
                .createdAt(u.getCreatedAt())
                .dailyDepositLimit(u.getDailyDepositLimit())
                .todayUsedDeposit(u.getTodayUsedDeposit() != null ? u.getTodayUsedDeposit() : 0L)
                .build());

        return OwnerUserDto.ListResponse.builder().summary(summary).users(users).build();
    }

    @Override
    @Transactional
    public Long createEmployeeByOwner(Long ownerUserId, OwnerUserDto.CreateRequest request) {
        User owner = requireOwnerWithStore(ownerUserId);

        if (!request.getPassword().equals(request.getConfirmPassword())) {
            throw new InoutException(ErrorCode.PASSWORD_CONFIRM_MISMATCH);
        }
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new InoutException(ErrorCode.DUPLICATE_EMAIL);
        }

        User employee = User.builder()
                .email(request.getEmail())
                .name(request.getName())
                .password(passwordEncoder.encode(request.getPassword()))
                .phone(request.getPhone())
                .birthday(request.getBirthday())
                .hireDate(request.getHireDate())
                .store(owner.getStore())
                .status(UserStatus.ACTIVE)
                .build();
        userRepository.save(employee);

        Role employeeRole = roleRepository.findByRoleName("ROLE_EMPLOYEE")
                .orElseThrow(() -> new InoutException(ErrorCode.ROLE_NOT_FOUND, "기본 권한 정보를 찾을 수 없습니다."));
        userRoleRepository.save(UserRole.builder().user(employee).role(employeeRole).build());
        log.info("[회원] 점주가 직원 등록: userId={}", employee.getId());
        return employee.getId();
    }

    @Override
    @Transactional
    public void updateEmployeeByOwner(Long ownerUserId, Long employeeUserId, OwnerUserDto.UpdateRequest request) {
        if (request == null || request.getStatus() == null) {
            throw new InoutException(ErrorCode.STATUS_REQUIRED);
        }
        User owner = requireOwnerWithStore(ownerUserId);
        User employee = requireSameStoreEmployee(owner, employeeUserId);
        employee.updateStatusAndStore(request.getStatus(), owner.getStore());
        log.info("[회원] 점주 변경: userId={}, 상태={}", employeeUserId, request.getStatus());
    }

    @Override
    @Transactional
    public void updateEmployeeDepositLimitByOwner(
            Long ownerUserId, Long employeeUserId, OwnerUserDto.DepositLimitRequest request) {
        User owner = requireOwnerWithStore(ownerUserId);
        User employee = requireSameStoreEmployee(owner, employeeUserId);
        try {
            employee.updateDailyDepositLimit(request != null ? request.getDailyDepositLimit() : null);
        } catch (IllegalArgumentException e) {
            throw new InoutException(ErrorCode.INVALID_DAILY_DEPOSIT_LIMIT, e.getMessage());
        }
        log.info("[회원] 점주가 하루 사용 한도 변경: userId={}, 한도={}", employeeUserId, employee.getDailyDepositLimit());
    }

    @Override
    @Transactional
    public void unlockEmployeeByOwner(Long ownerUserId, Long employeeUserId) {
        User owner = requireOwnerWithStore(ownerUserId);
        User employee = requireSameStoreEmployee(owner, employeeUserId);
        employee.resetLoginAttributes();
        log.info("[회원] 잠금 해제(점주): userId={}", employeeUserId);
    }

    @Override
    @Transactional
    public void sendPasswordResetMailByOwner(Long ownerUserId, Long employeeUserId) {
        User owner = requireOwnerWithStore(ownerUserId);
        User employee = requireSameStoreEmployee(owner, employeeUserId);

        UserPasswordResetInput input = new UserPasswordResetInput();
        input.setEmail(employee.getEmail());
        input.setName(employee.getName());
        input.setPhone(employee.getPhone());
        this.resetPassword(input);
    }

    private User requireOwnerWithStore(Long ownerUserId) {
        User owner = userRepository.findById(ownerUserId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        if (owner.getStore() == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }
        return owner;
    }

    private User requireSameStoreEmployee(User owner, Long employeeUserId) {
        User employee = userRepository.findById(employeeUserId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        if (employee.getStore() == null || !owner.getStore().getId().equals(employee.getStore().getId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN, "소속 매장의 직원만 관리할 수 있습니다.");
        }
        return employee;
    }

    private UserStatus parseUserStatus(String status) {
        if (!StringUtils.hasText(status)) {
            return null;
        }
        try {
            return UserStatus.fromApi(status);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String resolvePrimaryRoleName(User user) {
        return user.getUserRoles().stream()
                .map(ur -> ur.getRole().getRoleName())
                .findFirst()
                .orElse("ROLE_EMPLOYEE");
    }

    private static final Pattern USER_ID_KEYWORD =
            Pattern.compile("^(?:#|u=)(\\d{1,18})$", Pattern.CASE_INSENSITIVE);

    /** 검색어가 "#17" 또는 "u=17"이면 17, 아니면 null */
    static Long parseUserIdKeyword(String keyword) {
        if (!StringUtils.hasText(keyword)) {
            return null;
        }
        Matcher m = USER_ID_KEYWORD.matcher(keyword.strip());
        return m.matches() ? Long.valueOf(m.group(1)) : null;
    }
}