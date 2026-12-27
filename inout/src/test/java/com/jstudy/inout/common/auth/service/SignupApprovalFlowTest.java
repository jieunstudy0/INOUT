package com.jstudy.inout.common.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.jstudy.inout.common.auth.dto.SignupApprovalDto;
import com.jstudy.inout.common.auth.dto.UserInput;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.notification.service.Notifier;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.authentication.DisabledException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 이메일 가입 → 본사 가입 승인.
 * 가입은 누구든 '직원 · 매장 없음 · 승인 대기'이고 로그인할 수 없다. 본사가 역할·매장·재직 상태를 정해 승인해야 로그인된다.
 */
@SpringBootTest
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@ActiveProfiles("test")
class SignupApprovalFlowTest {

    @MockBean private MailComponent mailComponent;
    @MockBean private Notifier notifier;

    @Autowired private AuthService authService;
    @Autowired private SignupApprovalService approvalService;
    @Autowired private CustomUserDetailsService userDetailsService;
    @Autowired private UserRepository userRepository;
    @Autowired private UserRoleRepository userRoleRepository;
    @Autowired private com.jstudy.inout.common.auth.repository.RefreshTokenRepository refreshTokenRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private com.jstudy.inout.common.auth.repository.EmailVerificationRepository emailVerificationRepository;
    @Autowired private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @Autowired private UserManageService userManageService;
    @Autowired private com.jstudy.inout.common.auth.repository.RoleRepository roleRepository;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private org.springframework.test.web.servlet.MockMvc mockMvc;

    private TransactionTemplate tx;
    private Store store;
    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> emails = new ArrayList<>();

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(tm);
        // 테스트 DB에는 역할 행이 없을 수 있다 (RoleInitRunner가 돌지 않는 환경) — 없으면 만든다
        tx.executeWithoutResult(t -> {
            for (String name : List.of("ROLE_EMPLOYEE", "ROLE_OWNER")) {
                if (roleRepository.findByRoleName(name).isEmpty()) {
                    roleRepository.save(com.jstudy.inout.common.auth.entity.Role.builder().roleName(name).build());
                }
            }
        });
        store = tx.execute(t -> storeRepository.save(Store.builder().name("가입승인매장-" + suffix).address("서울").build()));
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(t -> {
            for (String email : emails) {
                userRepository.findByEmail(email).ifPresent(u -> {
                    refreshTokenRepository.findByUser(u).ifPresent(refreshTokenRepository::delete);
                    userRoleRepository.deleteByUser(u);
                    userRepository.delete(u);
                });
            }
            storeRepository.delete(storeRepository.findById(store.getId()).orElseThrow());
        });
    }

    @Test
    @DisplayName("이메일 가입은 점주로 신청해도 직원 권한·매장 없음·승인 대기로 저장되고, 고른 매장·역할은 신청 내용으로만 남는다")
    void signup_isPendingEmployee_cannotLogin() {
        String email = signup("pending");

        User user = load(email);
        assertThat(user.getStatus()).isEqualTo(UserStatus.PENDING);
        assertThat(user.getStore()).isNull();
        assertThat(roles(email)).containsExactly("ROLE_EMPLOYEE");
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername(email))
                .isInstanceOf(DisabledException.class)
                .hasMessageContaining("가입 승인 대기");
        assertThat(user.getPrivacyAgreedAt()).isNotNull();
        SignupApprovalDto.Pending row = approvalService.getPendingSignups().stream().filter(p -> p.email().equals(email)).findFirst().orElseThrow();
        assertThat(row.requestedRole()).isEqualTo("OWNER");
        assertThat(row.requestedStoreId()).isEqualTo(store.getId());
        assertThat(row.requestedStoreName()).isEqualTo(store.getName());
    }

    @Test
    @DisplayName("비밀번호 찾기: 메일 서버가 실패해도 오류로 끝나지 않고, 저장된 링크로 비밀번호를 바꿀 수 있다")
    void resetPassword_mailFails_stillSaved() {
        String email = signup("reset");
        User before = load(email);
        org.mockito.BDDMockito.given(mailComponent.send(any(), any(), eq(email), any(), eq("[INOUT] 비밀번호 재설정"), any()))
                .willThrow(new RuntimeException("메일 발송에 실패했습니다."));
        com.jstudy.inout.common.auth.dto.UserPasswordResetInput input = new com.jstudy.inout.common.auth.dto.UserPasswordResetInput();
        input.setEmail(email);
        input.setName(before.getName());
        input.setPhone(before.getPhone());

        authService.resetPassword(input);

        String key = load(email).getPasswordResetKey();
        assertThat(key).isNotNull();
        verify(mailComponent, timeout(5000)).send(any(), any(), eq(email), any(), eq("[INOUT] 비밀번호 재설정"),
                contains("/reset-password?key=" + key));
        authService.completePasswordReset(key, "newPassword123!");
        assertThat(passwordEncoder.matches("newPassword123!", load(email).getPassword())).isTrue();
    }

    @Test
    @DisplayName("점주·재직으로 승인하면 역할이 점주 하나로 바뀌고 매장이 정해지며 로그인할 수 있다. 다시 승인하면 ALREADY_PROCESSED")
    void approve_asOwner() {
        String email = signup("owner");
        Long userId = load(email).getId();

        approvalService.approve(1L, userId, new SignupApprovalDto.ApproveRequest("OWNER", store.getId(), "ACTIVE", null));

        User user = load(email);
        assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(user.getStore().getId()).isEqualTo(store.getId());
        assertThat(roles(email)).containsExactly("ROLE_OWNER");
        assertThat(user.getRequestedRole()).as("다 쓴 신청 내용은 비운다").isNull();
        assertThat(user.getRequestedStore()).isNull();
        assertThat(userDetailsService.loadUserByUsername(email).isEnabled()).isTrue();
        assertThatThrownBy(() -> approvalService.approve(1L, userId,
                new SignupApprovalDto.ApproveRequest("EMPLOYEE", store.getId(), "ACTIVE", null)))
                .extracting("code").isEqualTo(ErrorCode.ALREADY_PROCESSED);
    }

    @Test
    @DisplayName("입사일: 직원으로 신청하면 꼭 적어야 하고 승인 화면에 나온다. 본사가 고친 날짜로 승인되고, 점주는 입사일을 두지 않는다")
    void hireDate() {
        LocalDate written = LocalDate.now().minusDays(10);
        String email = "hire-" + suffix + "@signup-test.com";
        emails.add(email);
        verifyEmail(email);
        UserInput input = input(email);
        input.setRole("EMPLOYEE");
        assertThatThrownBy(() -> authService.addUser(input)).extracting("code").isEqualTo(ErrorCode.HIRE_DATE_REQUIRED);
        input.setHireDate(written);
        authService.addUser(input);   // 거절됐을 때 이메일 인증은 쓰이지 않았다

        Long userId = load(email).getId();
        assertThat(approvalService.getPendingSignups()).filteredOn(p -> p.email().equals(email))
                .extracting(SignupApprovalDto.Pending::hireDate).containsExactly(written);
        approvalService.approve(1L, userId, new SignupApprovalDto.ApproveRequest("EMPLOYEE", store.getId(), "ACTIVE", written.minusDays(3)));
        assertThat(load(email).getHireDate()).isEqualTo(written.minusDays(3));

        String owner = "hire-owner-" + suffix + "@signup-test.com";
        emails.add(owner);
        verifyEmail(owner);
        UserInput ownerInput = input(owner);
        ownerInput.setHireDate(written);
        authService.addUser(ownerInput);
        assertThat(load(owner).getHireDate()).isNull();
        approvalService.approve(1L, load(owner).getId(), new SignupApprovalDto.ApproveRequest("OWNER", store.getId(), "ACTIVE", written));
        assertThat(load(owner).getHireDate()).isNull();
    }

    @Test
    @DisplayName("휴직으로 승인하면 매장·역할은 정해지지만 아직 로그인할 수 없다")
    void approve_onLeave() {
        String email = signup("leave");
        approvalService.approve(1L, load(email).getId(), new SignupApprovalDto.ApproveRequest("EMPLOYEE", store.getId(), "ON_LEAVE", null));

        assertThat(load(email).getStatus()).isEqualTo(UserStatus.ON_LEAVE);
        assertThatThrownBy(() -> userDetailsService.loadUserByUsername(email)).isInstanceOf(DisabledException.class);
    }

    @Test
    @DisplayName("잘못된 역할·재직 상태·없는 매장이면 거절되고 승인 대기 그대로다")
    void approve_invalid_nothingChanged() {
        String email = signup("invalid");
        Long userId = load(email).getId();

        assertThatThrownBy(() -> approvalService.approve(1L, userId, new SignupApprovalDto.ApproveRequest("ADMIN", store.getId(), "ACTIVE", null)))
                .extracting("code").isEqualTo(ErrorCode.INVALID_SIGNUP_ROLE);
        assertThatThrownBy(() -> approvalService.approve(1L, userId, new SignupApprovalDto.ApproveRequest("EMPLOYEE", store.getId(), "RESIGNED", null)))
                .extracting("code").isEqualTo(ErrorCode.INVALID_SIGNUP_STATUS);
        assertThatThrownBy(() -> approvalService.approve(1L, userId, new SignupApprovalDto.ApproveRequest("EMPLOYEE", 999_999L, "ACTIVE", null)))
                .extracting("code").isEqualTo(ErrorCode.STORE_NOT_FOUND);

        assertThat(load(email).getStatus()).isEqualTo(UserStatus.PENDING);
        assertThat(roles(email)).containsExactly("ROLE_EMPLOYEE");
    }

    @Test
    @DisplayName("반려하면 가입 신청이 지워지고 같은 이메일로 다시 가입할 수 있다. 사유가 없으면 거절")
    void reject_deletes_andCanSignupAgain() {
        String email = signup("reject");
        Long userId = load(email).getId();

        assertThatThrownBy(() -> approvalService.reject(1L, userId, " "))
                .extracting("code").isEqualTo(ErrorCode.REJECT_REASON_REQUIRED);

        approvalService.reject(1L, userId, "등록된 직원 명단에 없습니다");

        assertThat(userRepository.findByEmail(email)).isEmpty();
        assertThatThrownBy(() -> authService.addUser(input(email))).as("인증은 한 번만 쓴다")
                .extracting("code").isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        verifyEmail(email);
        authService.addUser(input(email));
        assertThat(load(email).getStatus()).isEqualTo(UserStatus.PENDING);
    }

    @Test
    @DisplayName("로그인 API: 승인 대기면 '가입 승인 대기' 안내(ACCOUNT_DISABLED)가 오고 실패 횟수는 늘지 않는다. 승인하면 로그인된다")
    void loginApi_pendingThenApproved() throws Exception {
        String email = signup("login");
        String body = "{\"email\":\"" + email + "\",\"password\":\"pass1234\"}";

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/user/login")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.header.resultCode").value("ACCOUNT_DISABLED"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.header.message")
                        .value(org.hamcrest.Matchers.containsString("가입 승인 대기")));
        assertThat(load(email).getLoginFailCount()).isZero();

        approvalService.approve(1L, load(email).getId(), new SignupApprovalDto.ApproveRequest("EMPLOYEE", store.getId(), "ACTIVE", null));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/user/login")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.body.role").value("ROLE_EMPLOYEE"));
    }

    @Test
    @DisplayName("로그인 API: 비밀번호가 틀리면 승인 대기·휴직·퇴사 계정도 없는 계정과 똑같이 답하고 실패 횟수가 는다. 잠기면 맞는 비밀번호도 잠김으로 막는다")
    void loginApi_wrongPassword_hidesStatus() throws Exception {
        String unknown = login("nobody-" + suffix + "@signup-test.com", "wrong-pass", 401);
        String email = signup("hide");
        Long userId = load(email).getId();

        for (UserStatus status : List.of(UserStatus.PENDING, UserStatus.ON_LEAVE, UserStatus.RESIGNED)) {
            setStatus(userId, status);
            assertThat(login(email, "wrong-pass", 401)).as(status + " 계정").isEqualTo(unknown);
            assertThat(login(email, "pass1234", 403)).as(status + " 계정, 맞는 비밀번호").startsWith("ACCOUNT_DISABLED");
        }
        assertThat(load(email).getLoginFailCount()).as("틀린 3번만 센다").isEqualTo(3);

        login(email, "wrong-pass", 401);
        login(email, "wrong-pass", 401);
        assertThat(load(email).isLocked()).isTrue();
        assertThat(login(email, "wrong-pass", 403)).startsWith("ACCOUNT_LOCKED");
        assertThat(login(email, "pass1234", 403)).as("잠긴 뒤에는 비밀번호가 맞는지 알 수 없다").startsWith("ACCOUNT_LOCKED");
    }

    /** 로그인하고 "결과 코드|안내 문구"를 돌려준다. */
    private String login(String email, String password, int expectedStatus) throws Exception {
        String raw = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/user/login")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return com.jayway.jsonpath.JsonPath.read(raw, "$.header.resultCode") + "|"
                + com.jayway.jsonpath.JsonPath.read(raw, "$.header.message");
    }

    private void setStatus(Long userId, UserStatus status) {
        tx.executeWithoutResult(t -> org.springframework.test.util.ReflectionTestUtils.setField(
                userRepository.findById(userId).orElseThrow(), "status", status));
    }

    @Test
    @DisplayName("근무할 매장은 비워도 되지만 없는 매장·본사 사무실은 거절되고, 거절되면 이메일 인증은 남아 다시 신청할 수 있다")
    void signup_storeChoice() {
        Store hq = tx.execute(t -> storeRepository.save(Store.builder().name("가입시험-" + suffix + " 본사").address("서울").build()));
        try {
            assertThat(userManageService.getSignupStores()).extracting(s -> s.id()).contains(store.getId()).doesNotContain(hq.getId());

            String email = "choice-" + suffix + "@signup-test.com";
            emails.add(email);
            verifyEmail(email);
            for (Long bad : List.of(hq.getId(), 999_999L)) {
                UserInput input = input(email);
                input.setStoreId(bad);
                assertThatThrownBy(() -> authService.addUser(input)).extracting("code").isEqualTo(ErrorCode.STORE_NOT_FOUND);
            }
            UserInput input = input(email);
            input.setStoreId(null);
            input.setRole("EMPLOYEE");
            input.setHireDate(java.time.LocalDate.of(2026, 3, 2));
            authService.addUser(input);
            assertThat(load(email).getRequestedStore()).isNull();
        } finally {
            tx.executeWithoutResult(t -> storeRepository.deleteById(hq.getId()));
        }
    }

    private void verifyEmail(String email) {
        tx.executeWithoutResult(t -> {
            var v = new com.jstudy.inout.common.auth.entity.EmailVerification(email, "-", java.time.LocalDateTime.now());
            v.verify(passwordEncoder.encode("token"), java.time.LocalDateTime.now());
            emailVerificationRepository.save(v);
        });
    }

    private String signup(String prefix) {
        String email = prefix + "-" + suffix + "@signup-test.com";
        emails.add(email);
        verifyEmail(email);
        authService.addUser(input(email));
        return email;
    }

    private UserInput input(String email) {
        return UserInput.builder().email(email).name("가입자").password("pass1234").confirmPassword("pass1234")
                .phone("010-1234-5678").birthday(LocalDate.of(1995, 5, 5)).storeId(store.getId())
                .role("OWNER").emailToken("token").privacyAgreed(true).build();
    }

    private User load(String email) {
        return userRepository.findByEmail(email).orElseThrow();
    }

    private List<String> roles(String email) {
        return tx.execute(t -> userRoleRepository.findAll().stream()
                .filter(ur -> ur.getUser().getEmail().equals(email))
                .map(ur -> ur.getRole().getRoleName())
                .toList());
    }
}
