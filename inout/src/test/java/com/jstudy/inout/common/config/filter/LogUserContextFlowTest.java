package com.jstudy.inout.common.config.filter;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.common.auth.controller.AuthLoginController;
import com.jstudy.inout.common.auth.dto.AdminUserDto;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.repository.RefreshTokenRepository;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.auth.service.AuthService;
import com.jstudy.inout.common.auth.service.AuthServiceImpl;
import com.jstudy.inout.common.config.handler.CustomAccessDeniedHandler;
import com.jstudy.inout.common.config.handler.GlobalExceptionHandler;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.payment.entity.DepositSource;
import com.jstudy.inout.payment.service.DepositService;
import ch.qos.logback.classic.Level;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 로그에 누가(사용자·매장 번호) 어디서(주소) 거절당했는지 남는지,
 * 로그인 로그에 이메일이 그대로 남지 않는지, 본사가 로그의 번호로 회원을 찾을 수 있는지 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LogUserContextFlowTest {

    @MockBean private MailComponent mailComponent;
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper json;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserRoleRepository userRoleRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private AuthService authService;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private DepositService depositService;

    private final String email = "logctx-" + UUID.randomUUID().toString().substring(0, 8) + "@signup-test.com";
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final List<Logger> loggers = List.of(
            (Logger) LoggerFactory.getLogger(CustomAccessDeniedHandler.class),
            (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class),
            (Logger) LoggerFactory.getLogger(AuthLoginController.class),
            (Logger) LoggerFactory.getLogger(AuthServiceImpl.class),
            (Logger) LoggerFactory.getLogger(DepositService.class));
    private TransactionTemplate tx;
    private Store store;
    private User user;

    @BeforeEach
    void setUp() {
        appender.start();
        loggers.forEach(l -> l.addAppender(appender));
        tx = new TransactionTemplate(tm);
        tx.executeWithoutResult(t -> {
            Role role = roleRepository.findByRoleName("ROLE_EMPLOYEE")
                    .orElseGet(() -> roleRepository.save(Role.builder().roleName("ROLE_EMPLOYEE").build()));
            store = storeRepository.save(Store.builder().name("로그매장-" + email).address("서울").build());
            user = userRepository.save(User.builder().email(email).name("로그").password(passwordEncoder.encode("pass1234"))
                    .phone("010-0000-0000").birthday(LocalDate.of(1990, 1, 1)).store(store).build());
            userRoleRepository.save(UserRole.builder().user(user).role(role).build());
        });
    }

    @AfterEach
    void tearDown() {
        loggers.forEach(l -> l.detachAppender(appender));
        tx.executeWithoutResult(t -> {
            User saved = userRepository.findByEmail(email).orElseThrow();
            refreshTokenRepository.deleteByUser_Id(saved.getId());
            userRoleRepository.deleteByUser(saved);
            userRepository.delete(saved);
            storeRepository.deleteById(store.getId());
        });
    }

    @Test
    @DisplayName("직원이 본사 주소에 들어가면 권한 거절 로그에 사용자·매장 번호와 주소가 붙고, 요청이 끝나면 지워진다")
    void deniedRequest_logCarriesUserStoreAndUri() throws Exception {
        String token = login("pass1234");

        MockHttpServletResponse res = mockMvc.perform(MockMvcRequestBuilders.get("/api/admin/users")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(403);

        ILoggingEvent denied = appender.list.stream()
                .filter(e -> e.getFormattedMessage().startsWith("권한 거절"))
                .findFirst().orElseThrow();
        Map<String, String> mdc = denied.getMDCPropertyMap();
        assertThat(mdc).containsEntry("userId", String.valueOf(user.getId()))
                .containsEntry("storeId", String.valueOf(store.getId()))
                .containsEntry("method", "GET")
                .containsEntry("uri", "/api/admin/users")
                .containsKey("traceId");
        // 다음 요청에 남지 않도록 요청이 끝나면 비운다
        assertThat(MDC.get("userId")).isNull();
    }

    @Test
    @DisplayName("업무 거절은 오류 코드 이름만 남긴다")
    void businessRejection_logsCodeName() throws Exception {
        // 비밀번호를 틀리면 InoutException(UNAUTHORIZED)으로 거절된다
        mockMvc.perform(MockMvcRequestBuilders.post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", "wrong-pass")))).andReturn();

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .contains("업무 거절: UNAUTHORIZED");
    }

    @Test
    @DisplayName("로그인 로그에는 이메일을 가려서 남긴다")
    void loginLog_masksEmail() throws Exception {
        login("pass1234");
        mockMvc.perform(MockMvcRequestBuilders.post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", "wrong-pass")))).andReturn();

        List<String> logs = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(logs).anyMatch(l -> l.contains("lo***@signup-test.com"));
        assertThat(logs).noneMatch(l -> l.contains(email));
    }

    @Test
    @DisplayName("본사 회원 검색에 #번호나 로그에 찍힌 u=번호를 넣으면 그 회원 한 명만 나온다")
    void adminSearch_byUserNumber() {
        for (String keyword : List.of("#" + user.getId(), "u=" + user.getId(), " U=" + user.getId() + " ")) {
            AdminUserDto.ListResponse res = authService.getAdminUserList(null, null, keyword, PageRequest.of(0, 20));
            assertThat(res.getUsers().getContent()).extracting(AdminUserDto.UserListItem::getId)
                    .as(keyword).containsExactly(user.getId());
        }
        // 숫자만 넣으면 지금처럼 연락처로 찾는다 (번호 검색으로 바뀌지 않는다)
        AdminUserDto.ListResponse byPhone = authService.getAdminUserList(store.getId(), null, "01000000000", PageRequest.of(0, 20));
        assertThat(byPhone.getUsers().getContent()).extracting(AdminUserDto.UserListItem::getId).contains(user.getId());
    }

    @Test
    @DisplayName("비밀번호를 5번 틀리면 몇 번째 실패인지 남기고, 잠긴 순간은 WARN으로 남긴다")
    void loginLock_logsCountAndLockedMoment() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(MockMvcRequestBuilders.post("/api/user/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", "wrong-pass")))).andReturn();
        }

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .contains("[로그인] 실패 1회: userId=" + user.getId());
        ILoggingEvent locked = appender.list.stream()
                .filter(e -> e.getFormattedMessage().equals("[로그인] 실패 5회로 계정 잠김: userId=" + user.getId()))
                .findFirst().orElseThrow();
        assertThat(locked.getLevel()).isEqualTo(Level.WARN);
    }

    @Test
    @DisplayName("예치금이 바뀌면 종류·금액·매장·원래 건을 남기고, 사람이 쓴 설명 글은 남기지 않는다")
    void depositChange_logsWithoutDescription() {
        tx.executeWithoutResult(t -> {
            depositService.chargeStore(storeRepository.findById(store.getId()).orElseThrow(), user.getId(), user.getId(), null,
                    1_000L, "설명-비공개-메모", DepositSource.manual());
            t.setRollbackOnly();   // 계좌·거래 내역은 남기지 않는다. 로그만 본다
        });

        List<String> logs = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(logs).anyMatch(l -> l.startsWith("[예치금] CHARGE 1000원: storeId=" + store.getId())
                && l.contains("원래 건=MANUAL:null"));
        assertThat(logs).noneMatch(l -> l.contains("설명-비공개-메모"));
    }

    private String login(String password) throws Exception {
        MockHttpServletResponse res = mockMvc.perform(MockMvcRequestBuilders.post("/api/user/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password)))).andReturn().getResponse();
        assertThat(res.getStatus()).isEqualTo(200);
        return json.readTree(res.getContentAsString()).at("/body/accessToken").asText();
    }
}
