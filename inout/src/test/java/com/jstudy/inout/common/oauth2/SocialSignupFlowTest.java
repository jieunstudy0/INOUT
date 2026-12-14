package com.jstudy.inout.common.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import com.jstudy.inout.common.auth.dto.SignupApprovalDto;
import com.jstudy.inout.common.auth.dto.SocialOnboardingRequest;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.SignupRole;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.RefreshTokenRepository;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.auth.service.SignupApprovalService;
import com.jstudy.inout.common.auth.service.SocialOnboardingService;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.Notifier;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 소셜 가입도 이메일 가입처럼 본사 승인을 받아야 로그인할 수 있다.
 * (예전에는 구글 계정으로 들어와 점주를 고르면 바로 점주 권한이 되었다)
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SocialSignupFlowTest {

    @MockBean private MailComponent mailComponent;
    @MockBean private Notifier notifier;
    @Autowired private SocialOnboardingService onboardingService;
    @Autowired private SignupApprovalService approvalService;
    @Autowired private OAuth2AuthenticationSuccessHandler successHandler;
    @Autowired private UserRepository userRepository;
    @Autowired private UserRoleRepository userRoleRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private MockMvc mockMvc;

    private final String email = "social-" + UUID.randomUUID().toString().substring(0, 8) + "@signup-test.com";
    private TransactionTemplate tx;
    private Store store;
    private Long userId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(tm);
        tx.executeWithoutResult(t -> {
            for (String name : List.of("ROLE_EMPLOYEE", "ROLE_OWNER", "ROLE_GUEST")) {
                if (roleRepository.findByRoleName(name).isEmpty()) {
                    roleRepository.save(Role.builder().roleName(name).build());
                }
            }
            store = storeRepository.save(Store.builder().name("소셜가입매장-" + email).address("서울").build());
            User user = userRepository.save(User.builder().email(email).name("구글이름").password("-").phone("")
                    .birthday(LocalDate.of(1970, 1, 1)).provider("google").providerId("g-1").build());
            userRoleRepository.save(UserRole.builder().user(user).role(roleRepository.findByRoleName("ROLE_GUEST").orElseThrow()).build());
            userId = user.getId();
        });
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(t -> {
            userRepository.findByEmail(email).ifPresent(u -> {
                refreshTokenRepository.deleteByUser_Id(u.getId());
                userRoleRepository.deleteByUser(u);
                userRepository.delete(u);
            });
            storeRepository.deleteById(store.getId());
        });
    }

    @Test
    @DisplayName("처음 들어온 구글 사용자가 점주로 신청해도 권한·매장 없이 승인 대기가 되고, 쓰던 임시 토큰으로도 더는 들어올 수 없다")
    void onboarding_isPending() throws Exception {
        String guestUrl = login();
        assertThat(guestUrl).contains("/onboarding/complete-profile");
        String guestToken = UriComponentsBuilder.fromUriString(guestUrl).build().getQueryParams().getFirst("accessToken");
        String body = "{\"name\":\"김실명\",\"role\":\"OWNER\",\"phone\":\"010-1234-5678\",\"birthday\":\"1990-01-01\",\"storeId\":"
                + store.getId() + ",\"privacyAgreed\":%s}";

        mockMvc.perform(post(guestToken, body.formatted("false"))).andExpect(MockMvcResultMatchers.status().isBadRequest());
        mockMvc.perform(post(guestToken, body.formatted("true")))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.body.accessToken").doesNotExist());

        User user = load();
        assertThat(user.getStatus()).isEqualTo(UserStatus.PENDING);
        assertThat(user.getStore()).isNull();
        assertThat(roles(user)).containsExactly("ROLE_EMPLOYEE");
        assertThat(user.getRequestedRole()).isEqualTo(SignupRole.OWNER);
        assertThat(user.getPrivacyAgreedAt()).isNotNull();
        assertThat(user.getName()).isEqualTo("김실명");
        verify(notifier).send(eq(NotificationType.SIGNUP_REQUESTED), any(), contains("가맹점주 · 소셜가입매장"), eq(userId), any());

        mockMvc.perform(post(guestToken, body.formatted("true"))).andExpect(MockMvcResultMatchers.status().isUnauthorized());
        assertThat(refreshTokenRepository.findByUser(load()).isPresent()).isFalse();
        assertThatThrownBy(() -> onboardingService.complete(userId, request("EMPLOYEE", null)))
                .extracting("code").isEqualTo(ErrorCode.ALREADY_COMPLETED);
    }

    @Test
    @DisplayName("승인 대기면 구글로 다시 로그인해도 토큰 없이 로그인 화면으로 가고, 승인하면 여러 번 로그인할 수 있다")
    void login_pendingThenApproved() throws Exception {
        onboardingService.complete(userId, request("OWNER", store.getId()));

        assertThat(login()).contains("/login?oauth2Error=PENDING").doesNotContain("accessToken");
        assertThat(refreshTokenRepository.findByUser(load()).isPresent()).isFalse();

        SignupApprovalDto.Pending row = approvalService.getPendingSignups().stream().filter(p -> p.email().equals(email)).findFirst().orElseThrow();
        assertThat(row.provider()).isEqualTo("google");
        assertThat(row.requestedStoreId()).isEqualTo(store.getId());
        approvalService.approve(1L, userId, new SignupApprovalDto.ApproveRequest("OWNER", store.getId(), "ACTIVE", null));

        assertThat(login()).contains("/oauth2/callback").contains("role=ROLE_OWNER");
        assertThat(login()).as("두 번째 로그인").contains("/oauth2/callback").contains("accessToken=");
    }

    @Test
    @DisplayName("휴직·퇴사·잠긴 계정은 구글로도 로그인할 수 없다")
    void login_blocked() throws Exception {
        change(u -> u.updateStatusAndStore(UserStatus.ON_LEAVE, store));
        assertThat(login()).contains("oauth2Error=ON_LEAVE").doesNotContain("accessToken");
        change(u -> u.updateStatusAndStore(UserStatus.RESIGNED, null));
        assertThat(login()).contains("oauth2Error=RESIGNED").doesNotContain("accessToken");
        change(u -> {
            u.updateStatusAndStore(UserStatus.ACTIVE, store);
            for (int i = 0; i < 5; i++) {
                u.increaseFailedAttempt();
            }
        });
        assertThat(login()).contains("oauth2Error=LOCKED").doesNotContain("accessToken");
    }

    @Test
    @DisplayName("반려하면 지워지고(임시 로그인을 했어도), 없는 매장으로 신청하면 아무것도 바뀌지 않는다")
    void reject_andInvalidStore() throws Exception {
        login();
        assertThatThrownBy(() -> onboardingService.complete(userId, request("EMPLOYEE", 999_999L)))
                .extracting("code").isEqualTo(ErrorCode.STORE_NOT_FOUND);
        assertThat(roles(load())).containsExactly("ROLE_GUEST");

        onboardingService.complete(userId, request("EMPLOYEE", null));
        approvalService.reject(1L, userId, "직원 명단에 없습니다");
        assertThat(userRepository.findByEmail(email)).isEmpty();
    }

    /** 구글 인증이 끝난 다음 단계를 실행하고, 브라우저가 이동할 주소를 돌려준다 */
    private String login() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        successHandler.onAuthenticationSuccess(new MockHttpServletRequest(), response,
                new TestingAuthenticationToken(new CustomOAuth2UserDetails(load(), Map.of("sub", "g-1"), "sub"), null));
        return response.getRedirectedUrl();
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder post(String token, String body) {
        return MockMvcRequestBuilders.post("/api/auth/social/complete-profile")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static SocialOnboardingRequest request(String role, Long storeId) {
        return new SocialOnboardingRequest("김실명", role, "010-1234-5678", LocalDate.of(1990, 1, 1),
                "EMPLOYEE".equals(role) ? LocalDate.of(2026, 1, 2) : null, storeId, true);
    }

    private void change(java.util.function.Consumer<User> change) {
        tx.executeWithoutResult(t -> change.accept(load()));
    }

    private User load() {
        return userRepository.findByEmail(email).orElseThrow();
    }

    private static List<String> roles(User user) {
        return user.getUserRoles().stream().map(ur -> ur.getRole().getRoleName()).toList();
    }
}
