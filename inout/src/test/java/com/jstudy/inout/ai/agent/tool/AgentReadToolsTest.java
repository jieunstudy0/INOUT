package com.jstudy.inout.ai.agent.tool;

import static com.jstudy.inout.ai.agent.tool.AgentRole.ADMIN;
import static com.jstudy.inout.ai.agent.tool.AgentRole.EMPLOYEE;
import static com.jstudy.inout.ai.agent.tool.AgentRole.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.ai.agent.link.NavLink;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.dto.DeliveryTrackingDto;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.service.DeliveryTrackingService;
import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.entity.LeaveDraft;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.notification.entity.Notification;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.order.entity.Cart;
import com.jstudy.inout.order.entity.CartDetail;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.payment.entity.ChargeRequest;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import com.jstudy.inout.stock.entity.StockCountLine;
import com.jstudy.inout.stock.entity.StockCountReason;
import com.jstudy.inout.stock.entity.StockCountSheet;
import com.jstudy.inout.stock.entity.StoreStock;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
 * 조회 도구가 실제 Service·DB로 맞는 것만 돌려주는지 본다.
 * 테스트에 트랜잭션을 걸지 않는다. 실제로도 도구는 트랜잭션 밖에서 불려, 늦게 읽는 값이 있으면 여기서 드러난다.
 */
// 이 설정이 없으면 H2에 문의 표(TEXT 칼럼)가 만들어지지 않는다
@SpringBootTest(properties = "spring.jpa.properties.hibernate.globally_quoted_identifiers_skip_column_definitions=true")
@ActiveProfiles("test")
class AgentReadToolsTest {

    private static final String PHONE = "010-1234-5678";
    private static final String ADDRESS = "서울시 비밀구 비밀로 1";
    private static final String HEALTH = "디스크 수술";

    @MockBean private MailComponent mailComponent;
    @MockBean private DeliveryTrackingService trackingService;
    @Autowired private ToolExecutor executor;
    @Autowired private ToolRegistry registry;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager em;
    @Autowired private PlatformTransactionManager tm;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final Shop mine = new Shop("내매장 " + suffix, "내" + suffix);
    private final Shop other = new Shop("남매장 " + suffix, "남" + suffix);
    private ToolContext owner;
    private ToolContext employee;
    private ToolContext hq;

    private static class Shop {
        final String name;
        final String key;
        Long storeId, ownerId, employeeId, itemId, stockId, orderId, draftId, leaveId, inquiryToHq, inquiryToOwner, requestId, depositRequestId, sheetId;

        Shop(String name, String key) {
            this.name = name;
            this.key = key;
        }
    }

    @BeforeEach
    void setUp() {
        when(trackingService.track(any(), any())).thenReturn(tracking(true));
        new TransactionTemplate(tm).executeWithoutResult(t -> {
            create(mine);
            create(other);
            User admin = person("본사" + suffix, "ROLE_ADMIN", null);
            em.flush();
            hq = new ToolContext(admin.getId(), ADMIN, null, null, null, Map.of());
        });
        owner = new ToolContext(mine.ownerId, OWNER, mine.storeId, mine.name, null, Map.of());
        employee = new ToolContext(mine.employeeId, EMPLOYEE, mine.storeId, mine.name, null, Map.of());
    }

    private void create(Shop s) {
        Store store = Store.builder().name(s.name).address(ADDRESS).build();
        em.persist(store);
        User boss = person("점주" + s.key, "ROLE_OWNER", store);
        User staff = person("직원" + s.key, "ROLE_EMPLOYEE", store);
        ItemCategory category = ItemCategory.builder().categoryName("분류" + s.key).build();
        em.persist(category);
        Item item = Item.builder().name("상품" + s.key).category(category).unitPrice(1_000L).currentStock(3).minStockLevel(5).deleted(false).build();
        em.persist(item);
        StoreStock stock = StoreStock.create(store, item);
        stock.increase(2);
        em.persist(stock);

        OrderRequest order = order(staff, item, OrderStatus.APPROVED);
        em.persist(Delivery.builder().orderRequest(order).status(DeliveryStatus.SHIPPING).carrier("CJ대한통운").trackingNumber("T" + s.key)
                .receiverName("받는이").receiverPhone(PHONE).destinationAddress(ADDRESS).shippedAt(LocalDateTime.now().minusHours(3)).build());
        OrderRequest draft = order(staff, item, OrderStatus.REQUESTED);

        AnnualLeave leave = AnnualLeave.builder().user(staff).startDate(LocalDate.now().plusDays(3)).endDate(LocalDate.now().plusDays(3))
                .type(LeaveType.ANNUAL).reason(HEALTH).build();
        em.persist(leave);
        em.persist(new LeaveDraft(staff, LocalDate.now().plusDays(20), LocalDate.now().plusDays(20), LeaveType.SICK, HEALTH));
        DepositAccount account = DepositAccount.builder().user(boss).store(store).balance(70_000L).build();
        em.persist(account);
        em.persist(DepositHistory.builder().depositAccount(account).type(TransactionType.CHARGE).amount(70_000L).description("충전" + s.key)
                .processedBy(boss.getId()).requestedBy(boss.getId()).balanceAfter(70_000L).build());
        em.persist(ChargeRequest.builder().requestUser(boss).amount(50_000L).reason("충전이유" + s.key).build());
        Inquiry toHq = inquiry(staff, "본사문의" + s.key, InquiryTargetType.ADMIN);
        Inquiry toOwner = inquiry(staff, "점주문의" + s.key, InquiryTargetType.OWNER);
        inquiry(boss, "점주가본사에" + s.key, InquiryTargetType.ADMIN);
        ChangeRequest stockFix = request(store, staff, ChangeRequestCategory.STOCK_CORRECTION, "재고정정" + s.key, null);
        ChangeRequest deposit = request(store, staff, ChangeRequestCategory.DEPOSIT_CHARGE, "충전요청" + s.key, 30_000L);
        request(store, staff, ChangeRequestCategory.ITEM_INFO, "상품오류" + s.key, null);
        Cart cart = Cart.builder().user(staff).build();
        em.persist(cart);
        em.persist(CartDetail.builder().cart(cart).item(item).quantity(4).build());
        em.persist(Notification.of(staff.getId(), NotificationType.ORDER_APPROVED, "알림" + s.key, PHONE + "로 연락", "/emp/orders"));
        StockCountSheet sheet = StockCountSheet.create("S" + s.key, store, boss, true,
                List.of(StockCountLine.builder().lineNo(1).storeStock(stock).reason(StockCountReason.FULL_COUNT).build()));
        em.persist(sheet);
        em.flush();

        s.storeId = store.getId();
        s.ownerId = boss.getId();
        s.employeeId = staff.getId();
        s.itemId = item.getItemId();
        s.stockId = stock.getId();
        s.orderId = order.getId();
        s.draftId = draft.getId();
        s.leaveId = leave.getId();
        s.inquiryToHq = toHq.getId();
        s.inquiryToOwner = toOwner.getId();
        s.requestId = stockFix.getId();
        s.depositRequestId = deposit.getId();
        s.sheetId = sheet.getId();
    }

    private OrderRequest order(User staff, Item item, OrderStatus status) {
        OrderRequest order = OrderRequest.builder().requestUser(staff).status(status).totalPrice(3_000L).requestDate(LocalDateTime.now())
                .receiverName("받는이").receiverPhone(PHONE).destinationAddress(ADDRESS).build();
        em.persist(order);
        em.persist(OrderDetail.builder().orderRequest(order).item(item).requestQuantity(3).itemPriceSnapshot(1_000L)
                .status(status == OrderStatus.APPROVED ? OrderDetailStatus.APPROVED : OrderDetailStatus.WAITING).build());
        return order;
    }

    private Inquiry inquiry(User author, String title, InquiryTargetType target) {
        Inquiry inquiry = Inquiry.builder().title(title).content("내용 " + PHONE).author(author).targetType(target).build();
        em.persist(inquiry);
        return inquiry;
    }

    private ChangeRequest request(Store store, User staff, ChangeRequestCategory category, String title, Long amount) {
        ChangeRequest request = ChangeRequest.builder().store(store).requester(staff).category(category).title(title).content("요청내용")
                .amount(amount).build();
        em.persist(request);
        return request;
    }

    private User person(String name, String roleName, Store store) {
        User user = User.builder().email(UUID.randomUUID() + "@tool-test.com").password("encoded").name(name).phone(PHONE)
                .birthday(LocalDate.of(1990, 1, 1)).store(store).build();
        em.persist(user);
        Role role = em.createQuery("select r from Role r where r.roleName = :name", Role.class).setParameter("name", roleName)
                .getResultStream().findFirst().orElseGet(() -> {
                    Role created = Role.builder().roleName(roleName).build();
                    em.persist(created);
                    return created;
                });
        em.persist(UserRole.builder().user(user).role(role).build());
        return user;
    }

    private static DeliveryTrackingDto.TrackingResponse tracking(boolean made) {
        return DeliveryTrackingDto.TrackingResponse.builder().carrier("CJ대한통운").trackingNumber("1234567890").currentStatus("간선수송")
                .mockFallback(made).events(List.of(DeliveryTrackingDto.TrackingEvent.builder().time(LocalDateTime.now()).location("옥천HUB")
                        .status("간선수송").description("이동 중").build())).build();
    }

    private ToolExecution run(ToolContext ctx, String tool, String args) throws Exception {
        return executor.execute(ctx, tool, objectMapper.readTree(args));
    }

    /** 초안 도구는 AgentDraftToolsTest가 본다 */
    private List<AgentTool> readTools(AgentRole role) {
        return registry.toolsFor(role).stream().filter(t -> t.tier() == ToolTier.READ).toList();
    }

    private JsonNode read(ToolContext ctx, String tool, String args) throws Exception {
        ToolExecution done = run(ctx, tool, args);
        assertThat(done.step().ok()).as(tool + " " + args + " " + done.data()).isTrue();
        return done.data();
    }

    private void refused(ToolContext ctx, String tool, String args) throws Exception {
        ToolExecution done = run(ctx, tool, args);
        assertThat(done.step().ok()).as(tool + " " + args + " " + done.data()).isFalse();
        assertThat(done.data()).hasSize(1);
        assertThat(done.links()).isEmpty();
        // 예상하지 못한 오류가 아니라 Service나 도구가 이유를 대고 거절한 것이어야 한다
        assertThat(done.data().path("error").asText()).isNotEqualTo("정보를 가져오지 못했습니다.").doesNotContain(other.key);
    }

    @Test
    @DisplayName("역할마다 설계서에 적은 도구만 받는다")
    void toolsPerRole() {
        assertThat(registry.toolsFor(EMPLOYEE)).extracting(AgentTool::name).containsExactlyInAnyOrder(
                "getMyNotifications", "trackDelivery", "getChangeRequests", "getEmpDashboard", "getStoreStocks", "getStoreStockHistory",
                "getHqItems", "getAiStockSuggestions", "getCart", "getMyOrders", "getStoreDeliveries", "getPendingReceipts",
                "getStockCountSheets", "getMyLeaves", "getMyDeposit", "getMyInquiries",
                "addToCart", "prepareLeaveRequest", "openSavedLeaveForm", "prepareInquiry", "prepareChangeRequest");
        assertThat(registry.toolsFor(OWNER)).extracting(AgentTool::name).containsExactlyInAnyOrder(
                "getMyNotifications", "trackDelivery", "getChangeRequests", "getOwnerDashboard", "getStoreStocks", "getStoreStockHistory",
                "getOrderableItems", "getStoreOrders", "getStoreDeliveries", "getPendingReceipts", "getStockCountSheets", "getLeaveRequests",
                "getStaff", "getStoreDeposit", "getInquiries", "createOrderDraft", "prepareInquiry", "prepareChangeRequest");
        assertThat(registry.toolsFor(ADMIN)).extracting(AgentTool::name).containsExactlyInAnyOrder(
                "getMyNotifications", "trackDelivery", "getChangeRequests", "getAdminDashboard", "getOrders", "getItems", "getItemStockHistory",
                "getDeliveries", "getPendingCharges", "getDepositOverview", "getLeaves", "getUsers", "getInquiries", "getOperationsSummary",
                "draftInquiryReply", "runHqAutoOrderDraft");
        for (AgentRole role : AgentRole.values()) {
            assertThat(registry.toolsFor(role)).allMatch(t -> (t.tier() == ToolTier.READ) == t.name().matches("(get|track).*"));
        }
    }

    @Test
    @DisplayName("직원·점주의 모든 도구가 우리 매장 것만 돌려주고, 연락처·이메일·주소는 어디에도 없다")
    void storeToolsStayInStore() throws Exception {
        for (ToolContext ctx : List.of(employee, owner)) {
            for (AgentTool tool : readTools(ctx.role())) {
                String args = switch (tool.name()) {
                    case "trackDelivery" -> "{\"orderId\": " + mine.orderId + "}";
                    case "getStoreStockHistory" -> "{\"storeStockId\": " + mine.stockId + "}";
                    // 본사 상품은 모든 매장이 함께 본다
                    case "getHqItems", "getOrderableItems" -> "{\"keyword\": \"상품" + mine.key + "\"}";
                    default -> "{}";
                };
                ToolExecution done = run(ctx, tool.name(), args);
                String sent = done.data().toString();

                assertThat(done.step().ok()).as(ctx.role() + " " + tool.name() + " " + sent).isTrue();
                assertThat(done.links()).as(tool.name()).isNotEmpty();
                assertPersonalDataFree(tool.name(), sent);
                if (!tool.name().equals("getAiStockSuggestions")) {
                    assertThat(sent).as(tool.name()).doesNotContain(other.key);
                }
                // 빈 결과라서 통과한 것이 아닌지 본다. 요약은 숫자뿐이고, 점주에게 온 알림은 만들어 두지 않았다
                if (!List.of("getEmpDashboard", "getOwnerDashboard", "getMyNotifications", "getAiStockSuggestions").contains(tool.name())) {
                    assertThat(sent).as(ctx.role() + " " + tool.name()).contains(mine.key);
                }
            }
        }
    }

    @Test
    @DisplayName("본사의 모든 도구가 동작하고, 연락처·이메일·주소는 어디에도 없다")
    void hqToolsWork() throws Exception {
        for (AgentTool tool : readTools(ADMIN)) {
            String args = switch (tool.name()) {
                case "trackDelivery" -> "{\"orderId\": " + mine.orderId + "}";
                case "getItemStockHistory" -> "{\"itemId\": " + mine.itemId + "}";
                default -> "{}";
            };
            ToolExecution done = run(hq, tool.name(), args);

            assertThat(done.step().ok()).as(tool.name() + " " + done.data()).isTrue();
            assertThat(done.links()).as(tool.name()).isNotEmpty().allMatch(l -> l.path().startsWith("/admin/"));
            assertPersonalDataFree(tool.name(), done.data().toString());
        }
        // 한 사람·한 건을 자세히 볼 때가 개인정보가 가장 섞이기 쉽다
        for (JsonNode detail : List.of(
                read(hq, "getUsers", "{\"personId\": " + mine.employeeId + "}"),
                read(hq, "getOrders", "{\"orderId\": " + mine.orderId + "}"),
                read(hq, "getDeliveries", "{\"orderId\": " + mine.orderId + "}"),
                read(hq, "getInquiries", "{\"inquiryId\": " + mine.inquiryToHq + "}"),
                read(owner, "getStaff", "{\"staffId\": " + mine.employeeId + "}"),
                read(owner, "getStoreOrders", "{\"orderId\": " + mine.orderId + "}"),
                read(employee, "getMyOrders", "{\"orderId\": " + mine.orderId + "}"))) {
            assertPersonalDataFree("상세", detail.toString());
        }
    }

    private static void assertPersonalDataFree(String tool, String sent) {
        assertThat(sent).as(tool).doesNotContain(PHONE).doesNotContain("@tool-test.com").doesNotContain("비밀로").doesNotContain("1990-01-01")
                .doesNotContain("받는이");
    }

    @Test
    @DisplayName("직원 - 내 연차·장바구니·발주·문의·요청을 실제 값으로 답한다")
    void employeeValues() throws Exception {
        assertThat(read(employee, "getEmpDashboard", "{}").path("storeDepositBalanceWon").asLong()).isEqualTo(70_000);
        assertThat(read(employee, "getCart", "{}").path("totalWon").asLong()).isEqualTo(4_000);
        assertThat(read(employee, "getMyOrders", "{\"mineOnly\": true}").path("totalCount").asInt()).isEqualTo(2);
        assertThat(read(employee, "getStoreStocks", "{\"lowStockOnly\": true}").path("items").path(0).path("quantity").asInt()).isEqualTo(2);

        JsonNode leaves = read(employee, "getMyLeaves", "{\"status\": \"PENDING\"}");
        assertThat(leaves.path("leaves")).hasSize(1);
        assertThat(leaves.path("leaves").path(0).path("userContent").asText()).isEqualTo(HEALTH);
        assertThat(read(employee, "getMyLeaves", "{\"status\": \"APPROVED\"}").path("leaves")).isEmpty();
        // 임시저장은 신청과 따로, 본인에게만 나온다
        JsonNode withForms = read(employee, "getMyLeaves", "{}");
        assertThat(withForms.path("leaves")).hasSize(1);
        assertThat(read(employee, "getMyLeaves", "{\"status\": \"APPROVED\"}").path("savedForms")).hasSize(1);
        assertThat(withForms.path("savedForms")).hasSize(1);
        assertThat(withForms.path("savedForms").path(0).path("type").asText()).isEqualTo("병가");
        String savedId = withForms.path("savedForms").path(0).path("savedFormId").asText();
        assertThat(run(employee, "getMyLeaves", "{}").links().get(0).path()).isEqualTo("/emp/leaves/drafts/" + savedId);
        assertThat(read(owner, "getLeaveRequests", "{}").path("leaves")).hasSize(1);

        assertThat(titles(read(employee, "getMyInquiries", "{}").path("inquiries"))).containsExactly("본사문의" + mine.key);
        assertThat(titles(read(employee, "getMyInquiries", "{\"target\": \"OWNER\"}").path("inquiries"))).containsExactly("점주문의" + mine.key);
        assertThat(read(employee, "getMyDeposit", "{}").path("chargeRequestsToOwner").path(0).path("amountWon").asLong()).isEqualTo(30_000);
    }

    private static List<String> titles(JsonNode rows) {
        return rows.findValuesAsText("userContent");
    }

    @Test
    @DisplayName("버튼은 역할에 맞는 화면으로 간다")
    void linksFollowRole() throws Exception {
        assertThat(run(employee, "getStoreStocks", "{}").links()).extracting(NavLink::path)
                .containsExactly("/emp/stock-use", "/emp/stock-use/" + mine.stockId);
        assertThat(run(owner, "getStoreStocks", "{}").links()).extracting(NavLink::path)
                .containsExactly("/owner/store-stocks", "/owner/store-stocks/" + mine.stockId);
        assertThat(run(owner, "getOrderableItems", "{}").links()).extracting(NavLink::path).containsExactly("/owner/orders");
    }

    @Test
    @DisplayName("매장 격리 - 다른 매장의 번호로는 어떤 상세도 볼 수 없다")
    void refusesOtherStore() throws Exception {
        for (ToolContext ctx : List.of(employee, owner)) {
            refused(ctx, "trackDelivery", "{\"orderId\": " + other.orderId + "}");
            refused(ctx, "getStoreDeliveries", "{\"orderId\": " + other.orderId + "}");
            refused(ctx, "getStoreStockHistory", "{\"storeStockId\": " + other.stockId + "}");
            refused(ctx, "getStockCountSheets", "{\"sheetId\": " + other.sheetId + "}");
            refused(ctx, "getChangeRequests", "{\"requestId\": " + other.requestId + "}");
        }
        verify(trackingService, never()).track(any(), any());
        refused(employee, "getMyOrders", "{\"orderId\": " + other.orderId + "}");
        refused(employee, "getMyInquiries", "{\"inquiryId\": " + other.inquiryToHq + "}");
        refused(owner, "getStoreOrders", "{\"orderId\": " + other.orderId + "}");
        refused(owner, "getInquiries", "{\"inquiryId\": " + other.inquiryToOwner + "}");
        refused(owner, "getStaff", "{\"staffId\": " + other.employeeId + "}");
    }

    @Test
    @DisplayName("역할 - 직원은 점주 도구를, 점주는 본사 도구를 부를 수 없다")
    void refusesOtherRole() throws Exception {
        refused(employee, "getStoreDeposit", "{}");
        refused(employee, "getStaff", "{}");
        refused(employee, "getOrderableItems", "{}");
        refused(owner, "getDepositOverview", "{}");
        refused(owner, "getUsers", "{}");
        refused(owner, "getHqItems", "{}");
        refused(hq, "getStoreStocks", "{}");
    }

    @Test
    @DisplayName("연차 사유는 본인에게만 보낸다. 점주와 본사의 조회 결과에는 없다")
    void leaveReasonIsPrivate() throws Exception {
        JsonNode forOwner = read(owner, "getLeaveRequests", "{\"status\": \"PENDING\"}");
        JsonNode forHq = read(hq, "getLeaves", "{\"storeName\": \"" + mine.name + "\"}");

        assertThat(forOwner.path("totalCount").asInt()).isEqualTo(1);
        assertThat(forHq.path("totalCount").asInt()).isEqualTo(1);
        assertThat(forOwner.toString() + forHq).doesNotContain(HEALTH);
    }

    @Test
    @DisplayName("배송 위치 - 택배사 조회가 안 되어 지어낸 경로면 AI에 보내지 않는다")
    void madeUpTrackingIsNotSent() throws Exception {
        JsonNode made = read(employee, "trackDelivery", "{\"orderId\": " + mine.orderId + "}");
        assertThat(made.path("carrierStepsAvailable").asBoolean(true)).isFalse();
        assertThat(made.path("status").asText()).isEqualTo("배송 중");
        assertThat(made.toString()).doesNotContain("옥천");

        when(trackingService.track(any(), any())).thenReturn(tracking(false));
        JsonNode real = read(employee, "trackDelivery", "{\"orderId\": " + mine.orderId + "}");
        assertThat(real.path("carrierSteps").path(0).path("location").asText()).isEqualTo("옥천HUB");
        assertThat(real.path("carrierSteps").path(0).has("time")).isFalse();
    }

    @Test
    @DisplayName("조회는 아무것도 바꾸지 않는다 - 본사 문의와 알림이 '읽음'이 되지 않는다")
    void readingLeavesNoTrace() throws Exception {
        JsonNode detail = read(hq, "getInquiries", "{\"inquiryId\": " + mine.inquiryToHq + "}");
        assertThat(detail.path("userContent").asText()).startsWith("본사문의" + mine.key);
        assertThat(read(employee, "getMyNotifications", "{\"unreadOnly\": true}").path("latest")).hasSize(1);

        assertThat(em.createQuery("select i.isRead from Inquiry i where i.id = :id", Boolean.class)
                .setParameter("id", mine.inquiryToHq).getSingleResult()).isFalse();
        assertThat(read(employee, "getMyNotifications", "{}").path("unreadCount").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("수정 요청 - 충전 요청은 따로 물을 때만 나오고, 점주는 받은 요청과 보낸 요청을 나눠 본다")
    void changeRequests() throws Exception {
        assertThat(titles(read(owner, "getChangeRequests", "{}").path("requests"))).containsExactly("재고정정" + mine.key);
        assertThat(titles(read(owner, "getChangeRequests", "{\"category\": \"DEPOSIT_CHARGE\"}").path("requests")))
                .containsExactly("충전요청" + mine.key);
        assertThat(titles(read(owner, "getChangeRequests", "{\"box\": \"store\"}").path("requests")))
                .contains("상품오류" + mine.key).doesNotContain("충전요청" + mine.key);
        // 직원이 받은 요청을 달라고 해도 보낸 요청을, 본사가 매장 요청을 달라고 해도 받은 요청을 준다
        assertThat(read(employee, "getChangeRequests", "{\"box\": \"inbox\"}").path("box").asText()).isEqualTo("store");
        assertThat(read(hq, "getChangeRequests", "{\"box\": \"store\"}").path("box").asText()).isEqualTo("inbox");
        assertThat(read(owner, "getChangeRequests", "{\"requestId\": " + mine.requestId + "}").path("userContent").asText()).isEqualTo("요청내용");
    }

    @Test
    @DisplayName("본사 발주 조회 - 점주가 결제하기 전의 기안과 협력사 구매 발주는 번호를 알아도 보이지 않는다")
    void hqSeesOnlyPaidStoreOrders() throws Exception {
        Long purchaseId = new TransactionTemplate(tm).execute(t -> {
            OrderRequest purchase = OrderRequest.builder().requestUser(em.find(User.class, hq.userId())).status(OrderStatus.ORDERED)
                    .orderType(OrderType.HQ_PURCHASE).totalPrice(1_000L).requestDate(LocalDateTime.now()).receiverName("본사")
                    .receiverPhone(PHONE).destinationAddress(ADDRESS).build();
            em.persist(purchase);
            em.persist(OrderDetail.builder().orderRequest(purchase).item(em.find(Item.class, mine.itemId)).requestQuantity(1)
                    .itemPriceSnapshot(1_000L).status(OrderDetailStatus.WAITING).build());
            return purchase.getId();
        });

        refused(hq, "getOrders", "{\"orderId\": " + mine.draftId + "}");
        refused(hq, "getOrders", "{\"orderId\": " + purchaseId + "}");
        JsonNode listed = read(hq, "getOrders", "{\"keyword\": \"" + mine.name + "\"}");
        assertThat(listed.path("orders")).extracting(o -> o.path("orderId").asLong()).containsExactly(mine.orderId);
        assertThat(read(hq, "getOrders", "{\"orderId\": " + mine.orderId + "}").path("items").path(0).path("hqStock").asInt()).isEqualTo(3);
    }

    @Test
    @DisplayName("본사 매장 이름 - 띄어쓰기가 달라도 찾고, 여러 곳이거나 없으면 후보를 알려 되묻게 한다")
    void findsStoreByName() throws Exception {
        JsonNode one = read(hq, "getDepositOverview", "{\"storeName\": \"" + mine.name.replace(" ", "") + "\"}");
        assertThat(one.path("transactions")).hasSize(1);
        assertThat(one.path("transactions").path(0).path("storeName").asText()).isEqualTo(mine.name);

        assertThat(run(hq, "getUsers", "{\"storeName\": \"" + suffix + "\"}").data().path("error").asText())
                .contains("여러 곳", mine.name, other.name);
        assertThat(run(hq, "getLeaves", "{\"storeName\": \"없는매장" + suffix + "\"}").data().path("error").asText()).contains("매장이 없습니다");
        assertThat(read(hq, "getUsers", "{\"storeName\": \"" + mine.name + "\"}").path("totalCount").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("본사 운영 현황 - 이번 달 매장 발주 금액과 부족 상품을 실제 값으로 센다")
    void operations() throws Exception {
        JsonNode summary = read(hq, "getOperationsSummary", "{\"months\": 1}");

        assertThat(summary.path("monthlyOrderWon")).hasSize(1);
        assertThat(summary.path("monthlyOrderWon").path(0).path("month").asText())
                .isEqualTo("%d-%02d".formatted(LocalDate.now().getYear(), LocalDate.now().getMonthValue()));
        assertThat(summary.path("monthlyOrderWon").path(0).path("orderWon").asLong()).isGreaterThanOrEqualTo(6_000);
        assertThat(summary.path("itemsLowStock").asInt()).isGreaterThanOrEqualTo(2);
        refused(hq, "getOperationsSummary", "{\"months\": 100}");
    }
}
