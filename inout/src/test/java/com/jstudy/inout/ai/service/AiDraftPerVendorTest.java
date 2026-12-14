package com.jstudy.inout.ai.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.ai.service.AiAutoOrderService.AiOrderRecommendation;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import com.jstudy.inout.stock.entity.Vendor;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.VendorRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * AI 발주 초안은 협력사별로 나뉜다. 실제 구매 발주는 협력사마다 따로 나가기 때문이다.
 * 예전에는 상품 32종이 초안 한 건에 모두 들어갔고 협력사는 "(주)본사지정협력사" 하나로 고정이었다.
 */
@SpringBootTest
@ActiveProfiles("test")
class AiDraftPerVendorTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private AiAutoOrderPersistenceService persistenceService;
    @Autowired private com.jstudy.inout.order.service.OrderAdmService orderAdmService;
    @Autowired private com.jstudy.inout.order.service.HqProductionService hqProductionService;
    @Autowired private com.jstudy.inout.delivery.repository.DeliveryRepository deliveryRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserRoleRepository userRoleRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private Vendor beansVendor;
    private Vendor coldVendor;
    private ItemCategory category;
    private final List<Item> items = new ArrayList<>();
    private User admin;
    private UserRole grant;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        tx.executeWithoutResult(s -> {
            beansVendor = vendorRepository.save(Vendor.builder().name("원두사-" + suffix).phone("02-1").leadTimeDays(5).build());
            coldVendor = vendorRepository.save(Vendor.builder().name("냉장사-" + suffix).phone("02-2").leadTimeDays(2).build());
            category = categoryRepository.save(ItemCategory.builder().categoryName("협력사-" + suffix).build());
            items.add(itemRepository.save(item("원두A-" + suffix, beansVendor)));
            items.add(itemRepository.save(item("원두B-" + suffix, beansVendor)));
            items.add(itemRepository.save(item("우유-" + suffix, coldVendor)));
            items.add(itemRepository.save(item("컵-" + suffix, null)));
            admin = userRepository.save(User.builder().email("vendor-hq-" + suffix + "@inout-test.com").password("pw")
                    .name("본사").phone("010-0").birthday(LocalDate.of(1985, 1, 1)).build());
            Role role = roleRepository.findByRoleName("ROLE_ADMIN")
                    .orElseGet(() -> roleRepository.save(Role.builder().roleName("ROLE_ADMIN").build()));
            grant = userRoleRepository.save(UserRole.builder().user(admin).role(role).build());
        });
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(s -> {
            orderRepository.deleteAll(ourOrders());
            userRoleRepository.delete(grant);
            itemRepository.deleteAllById(items.stream().map(Item::getItemId).toList());
            vendorRepository.deleteAll(List.of(beansVendor, coldVendor));
            categoryRepository.delete(category);
            userRepository.delete(admin);
        });
    }

    @Test
    @DisplayName("협력사가 다른 상품은 다른 초안이 되고, 협력사 없는 상품은 기본 협력사 초안으로 모인다")
    void draftsAreSplitPerVendor() {
        Map<Long, Item> itemMap = new LinkedHashMap<>();
        List<AiOrderRecommendation> recs = new ArrayList<>();
        int qty = 10;
        for (Item item : items) {
            itemMap.put(item.getItemId(), item);
            recs.add(new AiOrderRecommendation(item.getItemId(), true, qty, "근거"));
        }

        int saved = persistenceService.saveDraftOrder(itemMap, recs, false);

        assertThat(saved).isEqualTo(3);
        tx.executeWithoutResult(s -> {
            List<OrderRequest> orders = ourOrders();
            assertThat(orders).hasSize(3).allSatisfy(o -> assertThat(o.getOrderType()).isEqualTo(OrderType.HQ_PURCHASE));
            assertThat(orders).extracting(OrderRequest::vendorName)
                    .containsExactlyInAnyOrder(beansVendor.getName(), coldVendor.getName(), Vendor.DEFAULT_NAME);
            OrderRequest beansOrder = orders.stream().filter(o -> o.getVendor() != null
                    && o.getVendor().getId().equals(beansVendor.getId())).findFirst().orElseThrow();
            assertThat(beansOrder.getOrderDetails()).hasSize(2);
            assertThat(beansOrder.getTotalPrice()).isEqualTo(2 * qty * 1_000L);
        });
    }

    @Test
    @DisplayName("공장이 만드는 상품은 공장 초안이 되고, 승인하면 배송 없이 생산 대기가 되어 생산을 시작할 수 있다. 공장이 중단이면 주 협력사 초안이 된다")
    void factoryItems_becomeProductionDraft() {
        Vendor[] factory = new Vendor[1];
        tx.executeWithoutResult(s -> {
            factory[0] = vendorRepository.save(Vendor.builder().name("공장-" + UUID.randomUUID().toString().substring(0, 8)).leadTimeDays(4)
                    .type(com.jstudy.inout.stock.entity.VendorType.FACTORY).build());
            itemRepository.findAllById(List.of(items.get(0).getItemId(), items.get(1).getItemId())).forEach(i -> i.assignFactory(factory[0]));
        });
        try {
            java.util.function.Supplier<OrderRequest> draft = () -> {
                Map<Long, Item> map = new LinkedHashMap<>();
                itemRepository.findAllActiveWithVendor().stream()
                        .filter(i -> i.getItemId().equals(items.get(0).getItemId()) || i.getItemId().equals(items.get(1).getItemId()))
                        .forEach(i -> map.put(i.getItemId(), i));
                List<Long> before = ourOrderIds();
                assertThat(persistenceService.saveDraftOrder(map, map.keySet().stream()
                        .map(id -> new AiOrderRecommendation(id, true, 10, "근거")).toList(), false)).isEqualTo(1);
                return orderRepository.findById(ourOrderIds().stream().filter(id -> !before.contains(id)).findFirst().orElseThrow()).orElseThrow();
            };

            OrderRequest made = draft.get();
            assertThat(made.getVendor().getId()).isEqualTo(factory[0].getId());
            // 승인 전에는 생산을 시작할 수 없다
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> hqProductionService.start(made.getId(), admin.getId()))
                    .isInstanceOf(com.jstudy.inout.common.exception.InoutException.class);

            // 하나는 승인, 하나는 반려 (PARTIAL) → 배송 없이 생산 대기 → 생산 시작 가능
            List<Long> lines = tx.execute(s -> orderRepository.findById(made.getId()).orElseThrow().getOrderDetails().stream()
                    .map(d -> d.getOrderDetailId()).sorted().toList());
            orderAdmService.processOrderItems(made.getId(), new com.jstudy.inout.order.dto.OrderProcessRequest(List.of(
                    new com.jstudy.inout.order.dto.OrderProcessRequest.ItemStatusUpdate(lines.get(0), com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED, null),
                    new com.jstudy.inout.order.dto.OrderProcessRequest.ItemStatusUpdate(lines.get(1), com.jstudy.inout.order.entity.OrderDetailStatus.REJECTED, null)), null),
                    admin.getId());
            assertThat(deliveryRepository.findByOrderRequest_Id(made.getId())).isEmpty();
            hqProductionService.start(made.getId(), admin.getId());
            assertThat(orderAdmService.getOrderDetail(made.getId()).getProductionStage())
                    .isEqualTo(com.jstudy.inout.order.entity.ProductionStage.IN_PROGRESS);

            tx.executeWithoutResult(s -> vendorRepository.findById(factory[0].getId()).orElseThrow().pause("점검", null, java.time.LocalDateTime.now()));
            assertThat(draft.get().getVendor().getId()).isEqualTo(beansVendor.getId());
        } finally {
            tx.executeWithoutResult(s -> {
                orderRepository.deleteAll(ourOrders());
                itemRepository.findAllById(items.stream().map(Item::getItemId).toList()).forEach(i -> i.assignFactory(null));
            });
            tx.executeWithoutResult(s -> vendorRepository.deleteById(factory[0].getId()));
        }
    }

    private List<Long> ourOrderIds() {
        return tx.execute(s -> ourOrders().stream().map(OrderRequest::getId).toList());
    }

    /** 이 테스트의 상품이 들어간 발주만 */
    private List<OrderRequest> ourOrders() {
        List<Long> ids = items.stream().map(Item::getItemId).toList();
        return orderRepository.findAll().stream()
                .filter(o -> o.getOrderDetails().stream().anyMatch(d -> ids.contains(d.getItem().getItemId())))
                .toList();
    }

    private Item item(String name, Vendor vendor) {
        return Item.builder().name(name).category(category).vendor(vendor).unitPrice(1_000L)
                .currentStock(0).minStockLevel(10).deleted(false).build();
    }
}
