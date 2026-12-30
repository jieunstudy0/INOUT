package com.jstudy.inout.common.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.jstudy.inout.common.auth.dto.UserInput;
import com.jstudy.inout.common.auth.dto.UserPasswordResetInput;
import com.jstudy.inout.common.auth.dto.UserUpdate;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.event.SignupMailEvent;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.config.demo.DemoAccounts;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @InjectMocks
    private AuthServiceImpl authService;

    @Mock private UserRepository userRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private UserRoleRepository userRoleRepository;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private StoreRepository storeRepository;
    @Mock private EmailVerificationService emailVerificationService;
    @Mock private SignupRequestService signupRequestService;
    @Mock private DemoAccounts demoAccounts;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(authService, "serverUrl", "http://localhost:8080");
    }

    @Test
    @DisplayName("회원가입 성공 - 이메일 인증을 쓰고 비밀번호를 암호화해 가입 신청으로 넘긴다")
    void addUser_Success() {
        UserInput request = UserInput.builder().email("test@test.com").name("테스터").phone("010-1234-5678")
                .password("password123!").confirmPassword("password123!").birthday(LocalDate.of(1990, 1, 1))
                .role("OWNER").storeId(1L).emailToken("token").privacyAgreed(true).build();
        SignupRequestService.Choice choice = new SignupRequestService.Choice(com.jstudy.inout.common.auth.entity.SignupRole.OWNER, null, null);
        given(userRepository.findByEmail(request.getEmail())).willReturn(Optional.empty());
        given(signupRequestService.resolve("OWNER", 1L, null)).willReturn(choice);
        given(passwordEncoder.encode(request.getPassword())).willReturn("encodedPassword");

        authService.addUser(request);

        verify(emailVerificationService).consume("test@test.com", "token");
        org.mockito.ArgumentCaptor<User> saved = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(signupRequestService).submit(saved.capture(), org.mockito.ArgumentMatchers.eq(choice));
        org.assertj.core.api.Assertions.assertThat(saved.getValue().getPassword()).isEqualTo("encodedPassword");
    }

    @Test
    @DisplayName("회원가입 실패 - 비밀번호 확인이 다르면 PASSWORD_MISMATCH, 저장하지 않는다")
    void addUser_Fail_PasswordMismatch() {
        UserInput request = new UserInput();
        request.setEmail("test2@test.com");
        request.setPassword("password123!");
        request.setConfirmPassword("password124!");
        request.setName("테스터");
        given(userRepository.findByEmail(request.getEmail())).willReturn(Optional.empty());

        assertThatThrownBy(() -> authService.addUser(request))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.PASSWORD_MISMATCH);
        verify(userRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("회원가입 실패 - 이미 존재하는 이메일이면 예외가 발생한다")
    void addUser_Fail_DuplicateEmail() {
        // given
        UserInput request = new UserInput();
        request.setEmail("duplicate@test.com");

        User existingUser = User.builder().email("duplicate@test.com").build();
        given(userRepository.findByEmail(request.getEmail())).willReturn(Optional.of(existingUser));

        // when & then
        assertThatThrownBy(() -> authService.addUser(request))
                .isInstanceOf(InoutException.class)
                .hasMessage("이미 사용 중인 이메일입니다.");
    }

    @Test
    @DisplayName("비밀번호 초기화 요청 성공 - 재설정 정보를 저장하고, 그 키가 든 링크 메일을 커밋 뒤에 보내도록 맡긴다")
    void resetPassword_Success() {
        // given
        UserPasswordResetInput request = new UserPasswordResetInput();
        request.setEmail("test@test.com");
        request.setName("테스터");
        request.setPhone("010-1234-5678");

        User user = User.builder().email("test@test.com").name("테스터").build();

        given(userRepository.findByEmailAndNameAndPhone(request.getEmail(), request.getName(), request.getPhone()))
                .willReturn(Optional.of(user));

        // when
        authService.resetPassword(request);

        // then
        assertThat(user.isPasswordResetYn()).isTrue();
        assertThat(user.getPasswordResetKey()).isNotNull();
        ArgumentCaptor<SignupMailEvent> mail = ArgumentCaptor.forClass(SignupMailEvent.class);
        verify(eventPublisher).publishEvent(mail.capture());
        assertThat(mail.getValue().toEmail()).isEqualTo("test@test.com");
        assertThat(mail.getValue().contents()).contains("http://localhost:8080/reset-password?key=" + user.getPasswordResetKey());
        assertThat(mail.getValue().title()).as("제목은 로그에 남는다").doesNotContain(user.getPasswordResetKey());
    }
    
    @Test
    @DisplayName("비밀번호 초기화 완료 성공 - 유효한 링크면 비밀번호가 변경된다")
    void completePasswordReset_Success() {
        // given
        User user = User.builder().email("test@test.com").password("oldPassword").build();
        user.setPasswordResetInfo("valid-uuid-key");
        // 요청 후 다른 필드 변경으로 updatedAt이 바뀌어도 만료 판단에는 영향이 없어야 한다
        ReflectionTestUtils.setField(user, "updatedAt", LocalDateTime.now().minusMinutes(40));

        given(userRepository.findByPasswordResetKey("valid-uuid-key")).willReturn(Optional.of(user));
        given(passwordEncoder.encode("newPassword123!")).willReturn("encodedNewPassword");

        // when
        authService.completePasswordReset("valid-uuid-key", "newPassword123!");

        // then
        assertThat(user.getPassword()).isEqualTo("encodedNewPassword");
        assertThat(user.isPasswordResetYn()).isFalse(); // 상태 원복 확인
    }

    @Test
    @DisplayName("비밀번호 초기화 완료 실패 - 링크 유효시간(30분) 초과 시 EXPIRED_LINK 예외가 발생한다")
    void completePasswordReset_Fail_ExpiredLink() {
        // given
        User user = User.builder().email("test@test.com").password("oldPassword").build();
        user.setPasswordResetInfo("expired-uuid-key");
        ReflectionTestUtils.setField(user, "passwordResetLimit", LocalDateTime.now().minusMinutes(10));
        // updatedAt이 최근이어도(로그인 실패 등으로 갱신) 만료는 유지되어야 한다
        ReflectionTestUtils.setField(user, "updatedAt", LocalDateTime.now());

        given(userRepository.findByPasswordResetKey("expired-uuid-key")).willReturn(Optional.of(user));

        // when & then
        assertThatThrownBy(() -> authService.completePasswordReset("expired-uuid-key", "newPassword123!"))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("만료되었습니다")
                .extracting("resultCode").isEqualTo("EXPIRED_LINK");
        assertThat(user.getPassword()).isEqualTo("oldPassword");
    }

    @Test
    @DisplayName("데모 계정은 비밀번호 재설정을 요청해도 링크를 만들지 않는다")
    void resetPassword_demoAccount_refused() {
        UserPasswordResetInput request = new UserPasswordResetInput();
        request.setEmail("admin1@test.com");
        request.setName("관리자");
        request.setPhone("010-1234-5678");
        User user = User.builder().email("admin1@test.com").name("관리자").build();
        given(userRepository.findByEmailAndNameAndPhone(request.getEmail(), request.getName(), request.getPhone()))
                .willReturn(Optional.of(user));
        willThrow(new InoutException(ErrorCode.DEMO_PASSWORD_LOCKED))
                .given(demoAccounts).requirePasswordChangeable("admin1@test.com");

        assertThatThrownBy(() -> authService.resetPassword(request))
                .extracting("resultCode").isEqualTo("DEMO_PASSWORD_LOCKED");
        assertThat(user.getPasswordResetKey()).isNull();
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    @DisplayName("데모 계정은 비밀번호를 여러 번 틀려도 잠기지 않는다")
    void loginFailed_demoAccount_neverLocks() {
        User user = User.builder().email("admin1@test.com").build();
        given(userRepository.findByEmail("admin1@test.com")).willReturn(Optional.of(user));
        given(demoAccounts.isShared("admin1@test.com")).willReturn(true);

        for (int i = 0; i < 6; i++) authService.loginFailed("admin1@test.com");

        assertThat(user.isLocked()).isFalse();
        assertThat(user.getLoginFailCount()).isZero();
    }

    @Test
    @DisplayName("일반 계정은 지금처럼 5번 틀리면 잠긴다")
    void loginFailed_normalAccount_locksAtFive() {
        User user = User.builder().email("user@example.com").build();
        given(userRepository.findByEmail("user@example.com")).willReturn(Optional.of(user));

        for (int i = 0; i < 4; i++) authService.loginFailed("user@example.com");
        assertThat(user.isLocked()).isFalse();
        authService.loginFailed("user@example.com");
        assertThat(user.isLocked()).isTrue();
    }

    @Test
    @DisplayName("비밀번호 초기화 요청 실패 - 회원이 없으면 404 USER_NOT_FOUND 예외가 발생한다")
    void resetPassword_Fail_UserNotFound() {
        // given
        UserPasswordResetInput request = new UserPasswordResetInput();
        request.setEmail("none@test.com");
        request.setName("없음");
        request.setPhone("010-0000-0000");
        given(userRepository.findByEmailAndNameAndPhone(request.getEmail(), request.getName(), request.getPhone()))
                .willReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> authService.resetPassword(request))
                .isInstanceOf(InoutException.class)
                .satisfies(e -> {
                    InoutException ex = (InoutException) e;
                    assertThat(ex.getStatus()).isEqualTo(404);
                    assertThat(ex.getResultCode()).isEqualTo("USER_NOT_FOUND");
                });
    }

    @Test
    @DisplayName("회원 정보 수정 성공 - 유효한 요청 시 전화번호와 매장이 변경된다")
    void updateUser_Success() {
        // given
        UserUpdate updateRequest = new UserUpdate();
        updateRequest.setPhone("010-9999-9999");
        updateRequest.setStoreId(2L);

        User user = User.builder().phone("010-1111-1111").build();
        Store newStore = Store.builder().id(2L).name("판교점").build();

        given(userRepository.findById(1L)).willReturn(Optional.of(user));
        given(storeRepository.findById(2L)).willReturn(Optional.of(newStore));

        // when
        authService.updateUser(1L, updateRequest);

        // then
        assertThat(user.getPhone()).isEqualTo("010-9999-9999");
        assertThat(user.getStore().getName()).isEqualTo("판교점");
    }

    @Test
    @DisplayName("내 정보 수정은 핸드폰 번호만 바꾸고, 이름·소속 매장·비밀번호는 그대로 둔다")
    void updateMyProfile_onlyPhone() {
        Store store = Store.builder().name("원래매장").build();
        User user = User.builder().name("원래이름").phone("010-0000-0000").password("encoded").store(store).build();
        given(userRepository.findById(5L)).willReturn(Optional.of(user));

        authService.updateMyProfile(5L, new com.jstudy.inout.common.auth.dto.UserProfileUpdateRequest(" 010-9999-8888 "));

        assertThat(user.getPhone()).isEqualTo("010-9999-8888");
        assertThat(user.getName()).isEqualTo("원래이름");
        assertThat(user.getStore()).isSameAs(store);
        assertThat(user.getPassword()).isEqualTo("encoded");
        org.mockito.Mockito.verifyNoInteractions(storeRepository, passwordEncoder);
    }
}
