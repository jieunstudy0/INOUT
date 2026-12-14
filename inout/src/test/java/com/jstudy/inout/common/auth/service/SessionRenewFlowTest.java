package com.jstudy.inout.common.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.RefreshTokenRepository;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 로그인 이어 가기: 만료된 요청은 AUTH_401, 갱신하면 같은 사람으로 계속 쓸 수 있고, 로그아웃·퇴사·잠김이면 이어지지 않는다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SessionRenewFlowTest {

    @MockBean private MailComponent mailComponent;
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper json;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserRoleRepository userRoleRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private PlatformTransactionManager tm;

    private final String email = "renew-" + UUID.randomUUID().toString().substring(0, 8) + "@signup-test.com";
    private TransactionTemplate tx;
    private Store store;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(tm);
        tx.executeWithoutResult(t -> {
            Role role = roleRepository.findByRoleName("ROLE_EMPLOYEE").orElseGet(() -> roleRepository.save(Role.builder().roleName("ROLE_EMPLOYEE").build()));
            store = storeRepository.save(Store.builder().name("연장매장-" + email).address("서울").build());
            User user = userRepository.save(User.builder().email(email).name("연장").password(passwordEncoder.encode("pass1234")).phone("010-0000-0000")
                    .birthday(LocalDate.of(1990, 1, 1)).store(store).build());
            userRoleRepository.save(UserRole.builder().user(user).role(role).build());
        });
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(t -> {
            User user = userRepository.findByEmail(email).orElseThrow();
            refreshTokenRepository.deleteByUser_Id(user.getId());
            userRoleRepository.deleteByUser(user);
            userRepository.delete(user);
            storeRepository.deleteById(store.getId());
        });
    }

    @Test
    @DisplayName("쓸 수 없는 토큰은 AUTH_401이고, 본문이나 쿠키의 refreshToken으로 새 토큰을 받으면 계속 쓸 수 있다")
    void renew_byBodyOrCookie() throws Exception {
        String refreshToken = login();
        MockHttpServletResponse denied = call(profile("expired.token.value"));
        assertThat(denied.getStatus()).isEqualTo(401);
        assertThat(json.readTree(denied.getContentAsString()).at("/header/resultCode").asText()).isEqualTo("AUTH_401");

        assertThat(call(profile(accessToken(call(refresh(Map.of("refreshToken", refreshToken), null))))).getStatus()).isEqualTo(200);
        assertThat(call(profile(accessToken(call(refresh(Map.of(), refreshToken))))).getStatus()).isEqualTo(200);
        assertThat(call(refresh(Map.of(), null)).getStatus()).isEqualTo(400);
        assertThat(call(profile(refreshToken)).getStatus()).as("refreshToken을 로그인 토큰처럼 쓸 수는 없다").isEqualTo(401);
    }

    @Test
    @DisplayName("로그인한 뒤에 휴직·퇴사·잠김이 되면 이어 주지 않는다")
    void renew_blockedAccount() throws Exception {
        String refreshToken = login();
        for (UserStatus status : new UserStatus[]{UserStatus.ON_LEAVE, UserStatus.RESIGNED}) {
            change(u -> u.updateStatusAndStore(status, store));
            assertThat(call(refresh(Map.of("refreshToken", refreshToken), null)).getStatus()).as(status.name()).isEqualTo(401);
        }
        change(u -> {
            u.updateStatusAndStore(UserStatus.ACTIVE, store);
            for (int i = 0; i < 5; i++) {
                u.increaseFailedAttempt();
            }
        });
        assertThat(call(refresh(Map.of("refreshToken", refreshToken), null)).getStatus()).as("잠김").isEqualTo(401);
        change(User::resetLoginAttributes);
        assertThat(call(refresh(Map.of("refreshToken", refreshToken), null)).getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("로그아웃하면 refreshToken이 무효가 되고 로그인 쿠키도 지워진다")
    void logout_endsSession() throws Exception {
        String refreshToken = login();
        String access = accessToken(call(refresh(Map.of("refreshToken", refreshToken), null)));

        MockHttpServletResponse out = call(MockMvcRequestBuilders.post("/api/user/logout").header("Authorization", "Bearer " + access));

        assertThat(out.getStatus()).isEqualTo(200);
        assertThat(out.getCookie("refreshToken").getMaxAge()).isZero();
        assertThat(call(refresh(Map.of("refreshToken", refreshToken), null)).getStatus()).isEqualTo(401);
    }

    private String login() throws Exception {
        MockHttpServletResponse res = call(MockMvcRequestBuilders.post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", "pass1234"))));
        return json.readTree(res.getContentAsString()).at("/body/refreshToken").asText();
    }

    private MockHttpServletRequestBuilder refresh(Map<String, String> body, String cookie) throws Exception {
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post("/api/user/refresh")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return cookie == null ? request : request.cookie(new Cookie("refreshToken", cookie));
    }

    private static MockHttpServletRequestBuilder profile(String token) {
        return MockMvcRequestBuilders.get("/api/user/profile").header("Authorization", "Bearer " + token);
    }

    private String accessToken(MockHttpServletResponse res) throws Exception {
        assertThat(res.getStatus()).isEqualTo(200);
        return json.readTree(res.getContentAsString()).at("/body/accessToken").asText();
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private void change(Consumer<User> change) {
        tx.executeWithoutResult(t -> change.accept(userRepository.findByEmail(email).orElseThrow()));
    }
}
