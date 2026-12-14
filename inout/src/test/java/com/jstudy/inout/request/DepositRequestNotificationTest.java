package com.jstudy.inout.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.notification.NotificationAwait;
import com.jstudy.inout.notification.dto.NotificationResponse;
import com.jstudy.inout.notification.entity.Notification;
import com.jstudy.inout.notification.repository.NotificationRepository;
import com.jstudy.inout.notification.service.NotificationService;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.Response;
import com.jstudy.inout.request.dto.ChangeRequestDtos.StatusRequest;
import com.jstudy.inout.request.dto.InboxFilter;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 직원의 예치금 충전 요청은 점주의 [예치금 → 직원 충전 요청]에서 처리한다.
 * 알림은 그 화면으로 이어지고, 같은 알림이 [알림] 목록과 예치금 화면 양쪽에 보인다.
 * [수정 요청] 받은 요청함에는 예치금 충전 요청이 빠진다.
 */
@SpringBootTest
@ActiveProfiles("test")
class DepositRequestNotificationTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private ChangeRequestService changeRequestService;
    @Autowired private ChangeRequestRepository requestRepository;
    @Autowired private NotificationService notificationService;
    @Autowired private NotificationRepository notificationRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserRoleRepository userRoleRepository;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private StoreStockRepository storeStockRepository;
    @Autowired private StoreStockHistoryRepository historyRepository;
    @Autowired private StockCountSheetRepository sheetRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private DeliveryRepository deliveryRepository;

    private StoreStockFixture f;
    private User owner;
    private User employee;
    private final List<UserRole> grants = new ArrayList<>();
    private final List<Long> requestIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        Store store = f.store("충전알림매장");
        owner = grant(f.user(store, "dn-owner"), "ROLE_OWNER");
        employee = grant(f.user(store, "dn-emp"), "ROLE_EMPLOYEE");
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> {
            requestRepository.deleteAllById(requestIds);
            for (User u : List.of(owner, employee)) {
                notificationRepository.deleteAll(notificationRepository.findAllByRecipientId(u.getId()));
            }
            userRoleRepository.deleteAll(grants);
        });
        f.cleanUp();
    }

    @Test
    @DisplayName("예치금 충전 요청 알림은 예치금 화면으로 이어지고, [알림]과 예치금 화면에 같은 알림이 보인다")
    void depositRequestNotification_sharedBetweenScreens() {
        Long deposit = create(ChangeRequestCategory.DEPOSIT_CHARGE, 500_000L);
        Long other = create(ChangeRequestCategory.OTHER, null);

        List<Notification> ownerInbox = NotificationAwait.inbox(notificationRepository, owner.getId(), 2);
        assertThat(ownerInbox).extracting(Notification::getLinkUrl)
                .containsExactlyInAnyOrder("/owner/deposit/requests", "/owner/requests/" + other);

        List<NotificationResponse> all = notificationService.getMyNotifications(owner.getId(), null, 0, 20).getContent();
        List<NotificationResponse> depositOnly = notificationService
                .getMyNotifications(owner.getId(), "/owner/deposit", 0, 20).getContent();
        assertThat(all).hasSize(2);
        assertThat(depositOnly).singleElement()
                .satisfies(n -> assertThat(n.getLinkUrl()).isEqualTo("/owner/deposit/requests"));
        // 같은 알림 한 건이 두 화면에 보인다 → 한쪽에서 읽으면 다른 쪽도 읽음
        Long id = depositOnly.get(0).getNotificationId();
        assertThat(all).extracting(NotificationResponse::getNotificationId).contains(id);
        notificationService.markRead(owner.getId(), id);
        assertThat(notificationService.getMyNotifications(owner.getId(), null, 0, 20).getContent())
                .filteredOn(n -> n.getNotificationId().equals(id)).singleElement()
                .satisfies(n -> assertThat(n.isRead()).isTrue());

        assertThat(requestIds).containsExactly(deposit, other);
    }

    @Test
    @DisplayName("점주 받은 요청함: 예치금 화면은 충전 요청만, [수정 요청]은 충전 요청을 빼고 보여 준다")
    void inbox_splitsDepositRequests() {
        Long deposit = create(ChangeRequestCategory.DEPOSIT_CHARGE, 500_000L);
        Long other = create(ChangeRequestCategory.OTHER, null);

        assertThat(changeRequestService.getInbox(owner.getId(), ActorRole.OWNER,
                InboxFilter.builder().category(ChangeRequestCategory.DEPOSIT_CHARGE).build(), 0).getContent())
                .extracting(Response::getRequestId).containsExactly(deposit);
        assertThat(changeRequestService.getInbox(owner.getId(), ActorRole.OWNER,
                InboxFilter.builder().excluded(ChangeRequestCategory.DEPOSIT_CHARGE).build(), 0).getContent())
                .extracting(Response::getRequestId).containsExactly(other);
        assertThat(changeRequestService.getInbox(owner.getId(), ActorRole.OWNER, InboxFilter.builder().build(), 0).getContent())
                .hasSize(2);
    }

    @Test
    @DisplayName("점주가 충전 요청을 반려하면 직원 알림은 직원의 충전 요청 화면으로 이어진다")
    void ownerReject_notifiesEmployeeToDepositScreen() {
        Long deposit = create(ChangeRequestCategory.DEPOSIT_CHARGE, 300_000L);
        changeRequestService.changeStatus(owner.getId(), ActorRole.OWNER, deposit,
                new StatusRequest(ChangeRequestStatus.REJECTED, "이번 주는 잔액으로 충분합니다"));

        assertThat(NotificationAwait.inbox(notificationRepository, employee.getId(), 1))
                .singleElement().satisfies(n -> assertThat(n.getLinkUrl()).isEqualTo("/emp/deposit/requests"));
    }

    private Long create(ChangeRequestCategory category, Long amount) {
        Long id = changeRequestService.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(category).amount(amount)
                .title(category.getLabel() + " 요청").content("내용").build(), null);
        requestIds.add(id);
        return id;
    }

    private User grant(User user, String roleName) {
        f.tx.executeWithoutResult(t -> {
            Role role = roleRepository.findByRoleName(roleName)
                    .orElseGet(() -> roleRepository.save(Role.builder().roleName(roleName).build()));
            grants.add(userRoleRepository.save(UserRole.builder()
                    .user(userRepository.findById(user.getId()).orElseThrow())
                    .role(role)
                    .build()));
        });
        return user;
    }
}
