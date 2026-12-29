package com.jstudy.inout.notification.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.dto.DeliveryDto;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.notification.NotificationAwait;
import com.jstudy.inout.notification.entity.Notification;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.repository.NotificationRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.AdjustRequest;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.UseRequest;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.service.StoreReceiptService;
import com.jstudy.inout.stock.service.StoreStockService;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 매장 재고 부족·배송 도착·도착 예정일 알림이 화면과 휴대폰으로 가는 흐름.
 * 바깥(브라우저 회사 서버)으로 보내는 마지막 한 걸음만 가짜다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StorePushFlowTest {

    private static final String P256DH = "B".repeat(87);
    private static final String AUTH = "A".repeat(22);
    private static final int QUIET_MS = 700;

    @DynamicPropertySource
    static void pushKey(DynamicPropertyRegistry registry) {
        registry.add("push.vapid-private-key", () -> TestPushKey.opensslBase64(TestPushKey.generate()));
    }

    @MockBean private MailComponent mailComponent;
    @MockBean private PushClient pushClient;

    @Autowired private MockMvc mockMvc;
    @Autowired private PushService pushService;
    @Autowired private PushSubscriptionRepository pushRepository;
    @Autowired private StoreStockService storeStockService;
    @Autowired private StoreReceiptService storeReceiptService;
    @Autowired private DeliveryService deliveryService;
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
    private Store store;
    private User owner;
    private User employee;
    private final List<UserRole> grants = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        store = f.store("푸시매장");
        owner = grant(f.user(store, "push-owner"), "ROLE_OWNER");
        employee = grant(f.user(store, "push-emp"), "ROLE_EMPLOYEE");
        given(pushClient.send(any(), any())).willReturn(201);
    }

    @AfterEach
    void tearDown() {
        pushRepository.deleteAll();
        f.tx.executeWithoutResult(t -> {
            for (User u : List.of(owner, employee)) {
                notificationRepository.deleteAll(notificationRepository.findAllByRecipientId(u.getId()));
            }
            userRoleRepository.deleteAll(grants);
        });
        f.cleanUp();
    }

    @Test
    @DisplayName("재고가 안전재고 이하로 내려간 순간에만 알리고, 이미 부족한 재고를 더 써도 다시 알리지 않는다")
    void lowStock_notifiesOnceWhenCrossing() throws Exception {
        Item item = f.item("우유", 100);
        f.storeStock(store, item, 10, 5, null);
        register(owner, "owner");
        register(employee, "emp");

        use(item, 4);   // 6개: 아직 넉넉하다
        verify(pushClient, after(QUIET_MS).never()).send(any(), any());

        use(item, 1);   // 5개: 안전재고에 닿았다
        verify(pushClient, timeout(5_000)).send(argThat(d -> d.getUserId().equals(owner.getId())),
                argThat(json -> json.contains("재고 부족") && json.contains("5개 남았습니다") && json.contains("/owner/store-stocks")));

        use(item, 2);   // 3개: 이미 알렸다
        assertThat(NotificationAwait.inboxAfterQuietPeriod(notificationRepository, owner.getId()))
                .extracting(Notification::getType).containsExactly(NotificationType.STOCK_LOW);
        // 재고를 쓴 사람은 이미 알고 있다
        assertThat(notificationRepository.findAllByRecipientId(employee.getId())).isEmpty();
        verify(pushClient, never()).send(argThat(d -> d.getUserId().equals(employee.getId())), any());
    }

    @Test
    @DisplayName("점주가 재고를 줄여 부족해지면 직원에게 알리고, 늘리면 알리지 않는다")
    void adjustDown_notifiesEmployee() {
        Item item = f.item("시럽", 100);
        f.storeStock(store, item, 3, 5, null);

        storeStockService.adjust(owner.getId(), new AdjustRequest(item.getItemId(), 9, "채움"));
        storeStockService.adjust(owner.getId(), new AdjustRequest(item.getItemId(), 0, "폐기"));

        assertThat(NotificationAwait.inbox(notificationRepository, employee.getId(), 1)).singleElement().satisfies(n -> {
            assertThat(n.getType()).isEqualTo(NotificationType.STOCK_LOW);
            assertThat(n.getLinkUrl()).isEqualTo("/emp/stock-use");
        });
        assertThat(notificationRepository.findAllByRecipientId(owner.getId())).isEmpty();
    }

    @Test
    @DisplayName("배송이 도착하면 발주한 직원과 점주에게 알리고, 각자 볼 수 있는 수령 확인 화면으로 이어진다")
    void arrived_notifiesStore() throws Exception {
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(f.item("컵", 10)), List.of(1));
        register(owner, "owner");
        register(employee, "emp");

        deliveryService.completeDelivery(order.getId(), null);

        verify(pushClient, timeout(5_000)).send(argThat(d -> d.getUserId().equals(employee.getId())),
                argThat(json -> json.contains("도착했습니다") && json.contains("/emp/receipts/" + order.getId())));
        verify(pushClient, timeout(5_000)).send(argThat(d -> d.getUserId().equals(owner.getId())),
                argThat(json -> json.contains("/owner/receipts/" + order.getId())));
    }

    @Test
    @DisplayName("출발할 때 적은 도착 예정일이 매장 화면에 보이고, 바꾸면 한 번 더 알린다. 휴대폰으로는 보내지 않는다")
    void expectedDate_shownAndChangeNotified() throws Exception {
        LocalDate today = LocalDate.now();
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.READY, List.of(f.item("빨대", 10)), List.of(1));
        register(owner, "owner");

        start(order, today.plusDays(2));
        assertThat(storeReceiptService.getPendingReceipts(employee.getId())).singleElement()
                .satisfies(r -> assertThat(r.getExpectedDate()).isEqualTo(today.plusDays(2)));

        deliveryService.changeExpectedDate(order.getId(), today.plusDays(3));
        deliveryService.changeExpectedDate(order.getId(), today.plusDays(3));   // 같은 날짜면 알리지 않는다

        NotificationAwait.inbox(notificationRepository, owner.getId(), 2);
        assertThat(NotificationAwait.inboxAfterQuietPeriod(notificationRepository, owner.getId())).hasSize(2)
                .anySatisfy(n -> assertThat(n.getMessage()).contains("도착 예정입니다"))
                .anySatisfy(n -> assertThat(n.getTitle()).contains("도착 예정일이").contains("바뀌었습니다"));
        verify(pushClient, never()).send(any(), any());
    }

    @Test
    @DisplayName("도착 예정일은 발송일부터 30일 안이어야 하고, 배송 중일 때만 바꿀 수 있다")
    void expectedDate_rules() {
        LocalDate today = LocalDate.now();
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.READY, List.of(f.item("뚜껑", 10)), List.of(1));

        assertCode(() -> start(order, today.minusDays(1)), ErrorCode.INVALID_EXPECTED_DATE);
        assertCode(() -> start(order, today.plusDays(31)), ErrorCode.INVALID_EXPECTED_DATE);
        assertCode(() -> deliveryService.changeExpectedDate(order.getId(), today), ErrorCode.INVALID_DELIVERY_STATUS);
        assertThat(f.deliveryOf(order).getStatus()).isEqualTo(DeliveryStatus.READY);
    }

    @Test
    @DisplayName("오래된 배송을 자동으로 완료할 때 매장에 알리고, 도착 예정일이 안 지난 배송은 그대로 둔다")
    void autoComplete_skipsNotYetDue() {
        OrderRequest old = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(f.item("오래된", 10)), List.of(1));
        OrderRequest late = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(f.item("늦는", 10)), List.of(1));
        deliveryService.changeExpectedDate(late.getId(), LocalDate.now().plusDays(1));

        deliveryService.autoCompleteShippedBefore(LocalDateTime.now().minusHours(1));

        assertThat(f.deliveryOf(old).getStatus()).isEqualTo(DeliveryStatus.COMPLETED);
        assertThat(f.deliveryOf(late).getStatus()).isEqualTo(DeliveryStatus.SHIPPING);
        NotificationAwait.inbox(notificationRepository, owner.getId(), 2);
        assertThat(NotificationAwait.inboxAfterQuietPeriod(notificationRepository, owner.getId()))
                .filteredOn(n -> n.getType() == NotificationType.DELIVERY_ARRIVED).singleElement()
                .satisfies(n -> assertThat(n.getLinkUrl()).isEqualTo("/owner/receipts/" + old.getId()));
    }

    @Test
    @DisplayName("알림을 끈 기기(410)는 지우고, 한 기기가 실패해도 나머지 기기로는 보낸다")
    void goneDeviceRemoved_othersStillSent() throws Exception {
        register(owner, "gone");
        register(owner, "broken");
        register(owner, "fine");
        given(pushClient.send(argThat(d -> d != null && d.getEndpoint().endsWith("gone")), any())).willReturn(410);
        given(pushClient.send(argThat(d -> d != null && d.getEndpoint().endsWith("broken")), any())).willThrow(new java.io.IOException("끊김"));
        Item item = f.item("원두", 100);
        f.storeStock(store, item, 6, 5, null);

        use(item, 1);

        verify(pushClient, timeout(5_000)).send(argThat(d -> d.getEndpoint().endsWith("fine")), any());
        verify(pushClient, after(QUIET_MS).times(3)).send(any(), any());
        assertThat(pushRepository.findAll()).extracting(PushSubscription::getEndpoint)
                .containsExactlyInAnyOrder(endpoint("broken"), endpoint("fine"));
    }

    @Test
    @DisplayName("같은 기기에서 다른 사람이 로그인하면 주인이 바뀌고, 남의 기기는 끌 수 없다")
    void sameDevice_changesOwner() {
        register(owner, "shared");
        register(employee, "shared");
        assertThat(pushRepository.findAll()).singleElement()
                .satisfies(d -> assertThat(d.getUserId()).isEqualTo(employee.getId()));

        pushService.unsubscribe(owner.getId(), endpoint("shared"));
        assertThat(pushRepository.count()).isEqualTo(1);
        pushService.unsubscribe(employee.getId(), endpoint("shared"));
        assertThat(pushRepository.count()).isZero();
    }

    @Test
    @DisplayName("퇴사한 사람의 기기로는 보내지 않는다")
    void resignedUser_notSent() {
        register(owner, "owner");
        register(employee, "emp");
        f.tx.executeWithoutResult(t -> userRepository.findById(employee.getId()).orElseThrow()
                .updateStatusAndStore(UserStatus.RESIGNED, null));

        assertThat(pushRepository.findAllOfActiveUsers(List.of(owner.getId(), employee.getId())))
                .extracting(PushSubscription::getUserId).containsExactly(owner.getId());
    }

    @Test
    @DisplayName("브라우저 회사 주소가 아니면 등록을 거절하고, 가입을 마치지 않은 사람은 부를 수 없다")
    void register_guards() throws Exception {
        assertCode(() -> pushService.subscribe(owner.getId(), new PushRequest.Subscribe("https://127.0.0.1/x", P256DH, AUTH)),
                ErrorCode.INVALID_PUSH_SUBSCRIPTION);
        assertThat(pushRepository.count()).isZero();

        mockMvc.perform(get("/api/push/config").with(user("guest").roles("GUEST"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/push/config").with(user("owner").roles("OWNER"))).andExpect(status().isOk());
    }

    private void use(Item item, int quantity) {
        storeStockService.use(employee.getId(), new UseRequest(item.getItemId(), quantity, null));
    }

    private void start(OrderRequest order, LocalDate expected) {
        deliveryService.startShipping(order.getId(),
                DeliveryDto.StartShippingRequest.builder().trackingNumber("560000000001").expectedDate(expected).build());
    }

    private void register(User user, String device) {
        pushService.subscribe(user.getId(), new PushRequest.Subscribe(endpoint(device), P256DH, AUTH));
    }

    private static String endpoint(String device) {
        return "https://fcm.googleapis.com/fcm/send/" + device;
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOf(InoutException.class).extracting("code").isEqualTo(code);
    }

    private User grant(User user, String roleName) {
        f.tx.executeWithoutResult(t -> {
            Role role = roleRepository.findByRoleName(roleName)
                    .orElseGet(() -> roleRepository.save(Role.builder().roleName(roleName).build()));
            grants.add(userRoleRepository.save(UserRole.builder()
                    .user(userRepository.findById(user.getId()).orElseThrow()).role(role).build()));
        });
        return user;
    }
}
