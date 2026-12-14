package com.jstudy.inout.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.dto.AdminUserDto;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.service.AuthService;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** 본사 관리자는 "인아웃 본사" 소속이다 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AdminStoreBackfillRunnerTest {

    @MockBean private MailComponent mailComponent;
    @Autowired private AdminStoreBackfillRunner runner;
    @Autowired private AuthService authService;
    @Autowired private UserRepository userRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private OrderRequestRepository orderRequestRepository;
    @Autowired private EntityManager em;

    private Store headquarters;
    private Store branch;

    @BeforeEach
    void setUp() {
        headquarters = storeRepository.findHeadquarters()
                .orElseGet(() -> storeRepository.save(Store.builder().name("인아웃 본사").address("서울").build()));
        branch = storeRepository.save(Store.builder().name("본사앞점").address("서울").build());
    }

    @Test
    @DisplayName("소속이 빈 관리자만 본사로 채운다. 매장이 있는 관리자, 퇴사한 관리자, 관리자가 아닌 사람은 그대로다")
    void fillsOnlyAdminsWithoutStore() {
        Long empty = user("empty", "ROLE_ADMIN", null, UserStatus.ACTIVE);
        Long onLeave = user("leave", "ROLE_ADMIN", null, UserStatus.ON_LEAVE);
        Long hasStore = user("store", "ROLE_ADMIN", branch, UserStatus.ACTIVE);
        Long resigned = user("resigned", "ROLE_ADMIN", null, UserStatus.RESIGNED);
        Long employee = user("emp", "ROLE_EMPLOYEE", null, UserStatus.ACTIVE);
        em.flush();

        runner.run(null);
        em.clear();

        assertThat(storeOf(empty)).isEqualTo(headquarters.getId());
        assertThat(storeOf(onLeave)).isEqualTo(headquarters.getId());
        assertThat(storeOf(hasStore)).isEqualTo(branch.getId());
        assertThat(storeOf(resigned)).isNull();
        assertThat(storeOf(employee)).isNull();
    }

    @Test
    @DisplayName("직원 상세에서 매장 없이 저장하면 관리자는 본사 소속이 되고, 관리자가 아니거나 퇴사면 소속이 없다")
    void updateByAdmin_defaultsToHeadquarters() {
        Long actor = user("actor", "ROLE_ADMIN", headquarters, UserStatus.ACTIVE);
        Long target = user("target", "ROLE_EMPLOYEE", branch, UserStatus.ACTIVE);
        em.flush();
        em.clear();

        update(actor, target, UserStatus.ACTIVE, true);
        assertThat(storeOf(target)).isEqualTo(headquarters.getId());
        update(actor, target, UserStatus.ACTIVE, false);
        assertThat(storeOf(target)).isNull();
        update(actor, target, UserStatus.RESIGNED, true);
        assertThat(storeOf(target)).isNull();
    }

    @Test
    @DisplayName("매장별 발주 순위에 본사의 입고 요청은 들어가지 않는다 (본사 관리자에게 소속이 생겨도 매장처럼 세지 않는다)")
    void storeRanking_excludesHqPurchase() {
        User admin = userRepository.findById(user("rank-admin", "ROLE_ADMIN", headquarters, UserStatus.ACTIVE)).orElseThrow();
        User employee = userRepository.findById(user("rank-emp", "ROLE_EMPLOYEE", branch, UserStatus.ACTIVE)).orElseThrow();
        em.persist(order(admin, OrderType.HQ_PURCHASE));
        em.persist(order(employee, OrderType.STORE_ORDER));
        em.flush();

        assertThat(orderRequestRepository.findTopStoreOrderFrequency(LocalDateTime.now().minusDays(1), OrderStatus.SENT_TO_HQ, PageRequest.of(0, 100)))
                .extracting(row -> row[0]).contains(branch.getName()).doesNotContain(headquarters.getName());
    }

    private static OrderRequest order(User user, OrderType type) {
        return OrderRequest.builder().requestUser(user).orderType(type).status(OrderStatus.APPROVED)
                .requestDate(LocalDateTime.now()).totalPrice(1000L).build();
    }

    private void update(Long actor, Long target, UserStatus status, boolean admin) {
        authService.updateUserByAdmin(actor, target, AdminUserDto.UpdateRequest.builder().status(status).isAdmin(admin).build());
        em.flush();
        em.clear();
    }

    private Long storeOf(Long userId) {
        Store store = userRepository.findById(userId).orElseThrow().getStore();
        return store == null ? null : store.getId();
    }

    private Long user(String prefix, String roleName, Store store, UserStatus status) {
        Role role = roleRepository.findByRoleName(roleName)
                .orElseGet(() -> roleRepository.save(Role.builder().roleName(roleName).build()));
        User user = userRepository.save(User.builder().email(prefix + "@hq-store-test.com").name(prefix).password("-").phone("010-0000-0000")
                .birthday(LocalDate.of(1990, 1, 1)).store(store).status(status).build());
        em.persist(UserRole.builder().user(user).role(role).build());
        return user.getId();
    }
}
