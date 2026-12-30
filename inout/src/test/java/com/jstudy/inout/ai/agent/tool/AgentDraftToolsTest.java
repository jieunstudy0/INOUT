package com.jstudy.inout.ai.agent.tool;

import static com.jstudy.inout.ai.agent.tool.AgentRole.ADMIN;
import static com.jstudy.inout.ai.agent.tool.AgentRole.EMPLOYEE;
import static com.jstudy.inout.ai.agent.tool.AgentRole.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jstudy.inout.ai.agent.link.ButtonKind;
import com.jstudy.inout.ai.service.AiAutoOrderService;
import com.jstudy.inout.ai.service.AiAutoOrderService.DraftResult;
import com.jstudy.inout.ai.service.AiCsService;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.dashboard.service.DashboardAggregateService;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.inquiry.entity.Inquiry;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.leave.service.LeaveDraftService;
import com.jstudy.inout.order.dto.OwnerOrderModifyRequest;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.order.service.OrderOwnerService;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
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

/** 초안 도구가 확정(결제·신청·등록)을 하지 않고, 남의 매장 것으로 초안을 만들지 못하는지 본다 */
@SpringBootTest
@ActiveProfiles("test")
class AgentDraftToolsTest {

    private static final long BALANCE = 70_000;

    @MockBean private MailComponent mailComponent;
    @MockBean private AiCsService aiCsService;
    @MockBean private AiAutoOrderService aiAutoOrderService;
    @Autowired private ToolExecutor executor;
    @Autowired private OrderOwnerService orderOwnerService;
    @Autowired private DashboardAggregateService dashboard;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager em;
    @Autowired private LeaveDraftService leaveDraftService;
    @Autowired private PlatformTransactionManager tm;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private ToolContext owner;
    private ToolContext employee;
    private ToolContext hq;
    private Long itemId;
    private Long otherItemId;
    private Long deletedItemId;
    private Long stockId;
    private Long otherStockId;
    private Long receivedOrderId;
    private Long arrivingOrderId;
    private Long otherOrderId;
    private Long inquiryId;
    private Long ownerInquiryId;

    @BeforeEach
    void setUp() {
        new TransactionTemplate(tm).executeWithoutResult(t -> {
            Store store = store("내매장");
            Store otherStore = store("남매장");
            User boss = person("점주", "ROLE_OWNER", store);
            User staff = person("직원", "ROLE_EMPLOYEE", store);
            User stranger = person("남직원", "ROLE_EMPLOYEE", otherStore);
            User admin = person("본사", "ROLE_ADMIN", null);
            ItemCategory category = ItemCategory.builder().categoryName("분류" + suffix).build();
            em.persist(category);
            Item beans = item("원두", category, 3, false);
            Item milk = item("우유", category, 100, false);
            Item gone = item("단종", category, 100, true);
            em.persist(DepositAccount.builder().user(boss).store(store).balance(BALANCE).build());
            StoreStock stock = StoreStock.create(store, beans);
            StoreStock otherStock = StoreStock.create(otherStore, beans);
            em.persist(stock);
            em.persist(otherStock);
            receivedOrderId = delivered(staff, beans, LocalDateTime.now().minusHours(1));
            arrivingOrderId = delivered(staff, beans, null);
            otherOrderId = delivered(stranger, beans, LocalDateTime.now().minusHours(1));
            em.persist(AnnualLeave.builder().user(staff).startDate(LocalDate.now().plusDays(10)).endDate(LocalDate.now().plusDays(11))
                    .type(LeaveType.ANNUAL).build());
            Inquiry toHq = Inquiry.builder().title("배송문의").content("언제 오나요").author(staff).targetType(InquiryTargetType.ADMIN).build();
            Inquiry toOwner = Inquiry.builder().title("휴무문의").content("쉬나요").author(staff).targetType(InquiryTargetType.OWNER).build();
            em.persist(toHq);
            em.persist(toOwner);
            em.flush();
            itemId = beans.getItemId();
            otherItemId = milk.getItemId();
            deletedItemId = gone.getItemId();
            stockId = stock.getId();
            otherStockId = otherStock.getId();
            inquiryId = toHq.getId();
            ownerInquiryId = toOwner.getId();
            owner = new ToolContext(boss.getId(), OWNER, store.getId(), store.getName(), null, Map.of());
            employee = new ToolContext(staff.getId(), EMPLOYEE, store.getId(), store.getName(), null, Map.of());
            hq = new ToolContext(admin.getId(), ADMIN, null, null, null, Map.of());
        });
    }

    private Store store(String name) {
        Store store = Store.builder().name(name + suffix).address("서울시 1").build();
        em.persist(store);
        return store;
    }

    private Item item(String name, ItemCategory category, int stock, boolean deleted) {
        Item item = Item.builder().name(name + suffix).category(category).unitPrice(1_000L).currentStock(stock).minStockLevel(5).deleted(deleted).build();
        em.persist(item);
        return item;
    }

    private Long delivered(User staff, Item item, LocalDateTime receivedAt) {
        OrderRequest order = OrderRequest.builder().requestUser(staff).status(OrderStatus.APPROVED).totalPrice(3_000L)
                .requestDate(LocalDateTime.now().minusDays(2)).receiverName("받는이").receiverPhone("010-1234-5678").destinationAddress("서울시 1").build();
        em.persist(order);
        em.persist(OrderDetail.builder().orderRequest(order).item(item).requestQuantity(3).itemPriceSnapshot(1_000L)
                .status(OrderDetailStatus.APPROVED).build());
        Delivery delivery = Delivery.builder().orderRequest(order).status(DeliveryStatus.SHIPPING).receiverName("받는이")
                .receiverPhone("010-1234-5678").destinationAddress("서울시 1").shippedAt(LocalDateTime.now().minusDays(1)).build();
        if (receivedAt != null) {
            delivery.confirmReceipt(staff, receivedAt);
        }
        em.persist(delivery);
        return order.getId();
    }

    private User person(String name, String roleName, Store store) {
        User user = User.builder().email(UUID.randomUUID() + "@tool-test.com").password("encoded").name(name).phone("010-1234-5678")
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

    private ToolExecution run(ToolContext ctx, String tool, String args) throws Exception {
        return executor.execute(ctx, tool, objectMapper.readTree(args));
    }

    private ToolExecution drafted(ToolContext ctx, String tool, String args) throws Exception {
        ToolExecution done = run(ctx, tool, args);
        assertThat(done.step().ok()).as(tool + " " + done.data()).isTrue();
        assertThat(done.draft()).as(tool + " " + done.data()).isNotNull();
        assertThat(done.draft().reviewLink().kind()).isEqualTo(ButtonKind.PRIMARY);
        return done;
    }

    /** 예상하지 못한 오류가 아니라 이유를 대고 거절했는지 본다 */
    private String refused(ToolContext ctx, String tool, String args) throws Exception {
        ToolExecution done = run(ctx, tool, args);
        assertThat(done.step().ok()).as(tool + " " + done.data()).isFalse();
        assertThat(done.draft()).isNull();
        String reason = done.data().path("error").asText();
        assertThat(reason).isNotEqualTo("정보를 가져오지 못했습니다.");
        return reason;
    }

    private long count(String entity) {
        return em.createQuery("select count(e) from " + entity + " e", Long.class).getSingleResult();
    }

    private long balance() {
        return em.createQuery("select a.balance from DepositAccount a where a.store.id = :id", Long.class)
                .setParameter("id", owner.storeId()).getSingleResult();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> prefillOf(ToolExecution done) {
        return (Map<String, Object>) done.draft().reviewLink().state().get("prefill");
    }

    @Test
    @DisplayName("발주 초안 - 결제 없이 점주 기안으로 저장하고, 기존 결제 화면의 Service로 그대로 결제된다")
    void orderDraft() throws Exception {
        long notifications = count("Notification");
        ToolExecution done = drafted(owner, "createOrderDraft", """
                {"items": [{"itemId": %d, "quantity": 2, "reason": "곧 떨어짐"}, {"itemId": %d, "quantity": 1}, {"itemId": %d, "quantity": 1}],
                 "memo": "메모", "deliveryDueDate": "%s"}""".formatted(itemId, otherItemId, itemId, LocalDate.now().plusDays(5)));
        Long orderId = done.data().path("orderId").asLong();

        new TransactionTemplate(tm).executeWithoutResult(t -> {
            OrderRequest saved = em.find(OrderRequest.class, orderId);
            assertThat(saved.getStatus()).isEqualTo(OrderStatus.REQUESTED);
            assertThat(saved.getRequestUser().getId()).isEqualTo(owner.userId());
            assertThat(saved.getTotalPrice()).isEqualTo(4_000);
            assertThat(saved.getMemo()).isEqualTo("메모");
            assertThat(saved.getDeliveryDueDate()).isEqualTo(LocalDate.now().plusDays(5));
            assertThat(saved.getOrderDetails()).hasSize(2).allMatch(OrderDetail::isAiSuggested);   // 같은 상품은 한 줄로 합친다
            assertThat(saved.getOrderDetails().get(0).getRequestQuantity()).isEqualTo(3);
            assertThat(saved.getOrderDetails().get(0).getAiReason()).isEqualTo("곧 떨어짐");
        });
        assertThat(balance()).isEqualTo(BALANCE);
        assertThat(count("Notification")).isEqualTo(notifications);
        assertThat(done.draft().reviewLink().path()).isEqualTo("/owner/orders/" + orderId);
        assertThat(done.data().path("warning").isNull()).isTrue();

        orderOwnerService.modifyAndApprove(owner.userId(), orderId, OwnerOrderModifyRequest.builder()
                .items(List.of(OwnerOrderModifyRequest.ItemLine.builder().itemId(itemId).quantity(3).build())).build());
        assertThat(balance()).isEqualTo(BALANCE - 3_000);
    }

    @Test
    @DisplayName("발주 초안 - 본사 대시보드의 'AI 입고 초안' 수에는 들어가지 않고, 본사 입고 초안만 센다")
    void orderDraftIsNotCountedAsHqInbound() throws Exception {
        long before = aiInboundDrafts();

        drafted(owner, "createOrderDraft", "{\"items\": [{\"itemId\": " + itemId + ", \"quantity\": 1}]}");
        assertThat(aiInboundDrafts()).isEqualTo(before);

        new TransactionTemplate(tm).executeWithoutResult(t -> {
            OrderRequest purchase = OrderRequest.builder().requestUser(em.find(User.class, hq.userId())).orderType(OrderType.HQ_PURCHASE)
                    .status(OrderStatus.REQUESTED).totalPrice(1_000L).requestDate(LocalDateTime.now())
                    .receiverName("본사").receiverPhone("010-1234-5678").destinationAddress("서울시 1").build();
            em.persist(purchase);
            em.persist(OrderDetail.builder().orderRequest(purchase).item(em.find(Item.class, itemId)).requestQuantity(1)
                    .itemPriceSnapshot(1_000L).status(OrderDetailStatus.WAITING).isAiSuggested(true).build());
        });
        assertThat(aiInboundDrafts()).isEqualTo(before + 1);
    }

    private long aiInboundDrafts() {
        dashboard.evictCachedAggregateSummary();
        return dashboard.getCachedAggregateSummary().getAiSuggestedPendingOrderCount();
    }

    @Test
    @DisplayName("발주 초안 - 본사 재고가 모자라면 막지 않고, 승인 때 반려될 수 있다고 카드와 AI에 알린다")
    void orderDraftWarnsShortage() throws Exception {
        ToolExecution done = drafted(owner, "createOrderDraft",
                "{\"items\": [{\"itemId\": %d, \"quantity\": 4}, {\"itemId\": %d, \"quantity\": 4}]}".formatted(itemId, otherItemId));

        assertThat(done.data().path("warning").asText()).contains("원두" + suffix, "본사 재고 3개", "반려될 수").doesNotContain("우유");
        assertThat(done.draft().summary()).contains("합계 8,000원", "반려될 수");
    }

    @Test
    @DisplayName("발주 초안 - 없는 상품이나 지난 기한, 0개는 거절하고 아무것도 저장하지 않는다. 직원과 본사는 쓸 수 없다")
    void orderDraftRefuses() throws Exception {
        long orders = count("OrderRequest");
        String good = "{\"itemId\": " + itemId + ", \"quantity\": 1}";

        assertThat(refused(owner, "createOrderDraft", "{\"items\": [" + good + ", {\"itemId\": " + deletedItemId + ", \"quantity\": 1}]}"))
                .contains(String.valueOf(deletedItemId));
        refused(owner, "createOrderDraft", "{\"items\": [" + good + "], \"deliveryDueDate\": \"" + LocalDate.now() + "\"}");
        refused(owner, "createOrderDraft", "{\"items\": [" + good + "], \"deliveryDueDate\": \"다음주\"}");
        refused(owner, "createOrderDraft", "{\"items\": [{\"itemId\": " + itemId + ", \"quantity\": 0}]}");
        refused(owner, "createOrderDraft", "{\"items\": []}");
        refused(employee, "createOrderDraft", "{\"items\": [" + good + "]}");
        refused(hq, "createOrderDraft", "{\"items\": [" + good + "]}");

        assertThat(count("OrderRequest")).isEqualTo(orders);
    }

    @Test
    @DisplayName("장바구니 - 담기만 하고 기안은 만들지 않는다. 못 담은 품목과 본사 재고 부족을 나눠 알린다")
    void cart() throws Exception {
        long orders = count("OrderRequest");
        String args = "{\"items\": [{\"itemId\": %d, \"quantity\": 2}, {\"itemId\": %d, \"quantity\": 1}, {\"itemId\": %d, \"quantity\": 1}]}"
                .formatted(itemId, otherItemId, deletedItemId);

        JsonNode first = drafted(employee, "addToCart", args).data();
        assertThat(first.path("failed")).hasSize(1);
        assertThat(first.path("failed").path(0).path("itemId").asLong()).isEqualTo(deletedItemId);
        assertThat(first.path("added")).hasSize(2).noneMatch(a -> a.path("hqStockShort").asBoolean());

        ToolExecution again = drafted(employee, "addToCart", "{\"items\": [{\"itemId\": " + itemId + ", \"quantity\": 2}]}");
        assertThat(again.data().path("added").path(0).path("inCart").asInt()).isEqualTo(4);   // 이미 담긴 2개에 더했다
        assertThat(again.draft().summary()).contains("본사 재고 3개");
        assertThat(again.draft().reviewLink().path()).isEqualTo("/emp/cart");

        refused(employee, "addToCart", "{\"items\": [{\"itemId\": " + deletedItemId + ", \"quantity\": 1}]}");
        refused(owner, "addToCart", args);
        assertThat(count("OrderRequest")).isEqualTo(orders);
    }

    @Test
    @DisplayName("연차 신청서 - 저장하지 않고 입력칸만 채운다. 겹치는 날짜와 뒤바뀐 날짜는 거절한다")
    void leave() throws Exception {
        long before = count("AnnualLeave");
        LocalDate day = LocalDate.now().plusDays(20);

        ToolExecution half = drafted(employee, "prepareLeaveRequest", "{\"leaveType\": \"HALF_DAY\", \"startDate\": \"" + day + "\"}");
        assertThat(prefillOf(half)).isEqualTo(Map.of("startDate", day.toString(), "endDate", day.toString(), "type", "HALF_DAY"));
        assertThat(half.data().path("days").asDouble()).isEqualTo(0.5);
        assertThat(half.data().path("saved").asBoolean(true)).isFalse();
        assertThat(half.draft().reviewLink().path()).isEqualTo("/emp/leaves/register");

        ToolExecution many = drafted(employee, "prepareLeaveRequest",
                "{\"startDate\": \"%s\", \"endDate\": \"%s\", \"reason\": \"여행\"}".formatted(day, day.plusDays(19)));
        assertThat(many.data().path("warning").asText()).contains("남은 연차(15일)");
        assertThat(prefillOf(many)).containsEntry("reason", "여행");

        assertThat(refused(employee, "prepareLeaveRequest", "{\"startDate\": \"" + LocalDate.now().plusDays(11) + "\"}")).contains("겹칩니다");
        refused(employee, "prepareLeaveRequest", "{\"startDate\": \"%s\", \"endDate\": \"%s\"}".formatted(day, day.minusDays(1)));
        refused(employee, "prepareLeaveRequest", "{\"startDate\": \"2026-02-30\"}");
        LocalDate yesterday = LocalDate.now().minusDays(1);
        assertThat(refused(employee, "prepareLeaveRequest", "{\"startDate\": \"" + yesterday + "\"}")).contains("병가만");
        assertThat(drafted(employee, "prepareLeaveRequest", "{\"leaveType\": \"SICK\", \"startDate\": \"" + yesterday + "\"}")
                .data().path("warning").asText()).contains("지난 날짜");
        refused(owner, "prepareLeaveRequest", "{\"startDate\": \"" + day + "\"}");
        assertThat(count("AnnualLeave")).isEqualTo(before);
    }

    @Test
    @DisplayName("저장한 연차 신청서 열기 - 하나면 바로 열고, 여러 건이면 어느 것인지 묻게 한다. 남의 것은 열 수 없고 아무것도 바꾸지 않는다")
    void openSavedLeaveForm() throws Exception {
        long before = count("LeaveDraft");
        assertThat(refused(employee, "openSavedLeaveForm", "{}")).contains("임시저장한 연차 신청서가 없습니다");
        LocalDate day = LocalDate.now().plusDays(20);
        Long first = savedLeaveForm(employee.userId(), day);

        ToolExecution opened = drafted(employee, "openSavedLeaveForm", "{}");
        assertThat(opened.draft().reviewLink().path()).isEqualTo("/emp/leaves/drafts/" + first);
        assertThat(opened.draft().reviewLink().state()).isEqualTo(Map.of("autoOpen", true));
        assertThat(opened.draft().summary()).contains(day.toString(), "가족 행사");

        Long second = savedLeaveForm(employee.userId(), LocalDate.now().minusDays(1));
        assertThat(refused(employee, "openSavedLeaveForm", "{}")).contains("savedFormId " + first, "savedFormId " + second);
        ToolExecution past = drafted(employee, "openSavedLeaveForm", "{\"savedFormId\": " + second + "}");
        assertThat(past.data().path("warning").asText()).contains("지난 날짜");

        Long others = savedLeaveForm(owner.userId(), day);
        assertThat(refused(employee, "openSavedLeaveForm", "{\"savedFormId\": " + others + "}")).contains("없습니다");
        refused(owner, "openSavedLeaveForm", "{}");
        assertThat(count("LeaveDraft")).isEqualTo(before + 3);
    }

    private Long savedLeaveForm(Long userId, LocalDate day) {
        return leaveDraftService.save(userId, AnnualLeaveDto.CreateRequest.builder()
                .startDate(day).endDate(day).type(LeaveType.ANNUAL).reason("가족 행사").build());
    }

    @Test
    @DisplayName("문의 글 - 저장하지 않고 입력칸만 채운다. 점주는 점주에게 보낼 수 없다")
    void inquiry() throws Exception {
        long before = count("Inquiry");

        ToolExecution toOwner = drafted(employee, "prepareInquiry", "{\"target\": \"OWNER\", \"title\": \"휴무\", \"content\": \"문의합니다\"}");
        assertThat(prefillOf(toOwner)).isEqualTo(Map.of("targetType", "OWNER", "title", "휴무", "content", "문의합니다"));
        assertThat(toOwner.draft().reviewLink().path()).isEqualTo("/emp/inquiries/new");
        assertThat(drafted(owner, "prepareInquiry", "{\"title\": \"a\", \"content\": \"b\"}").draft().reviewLink().path())
                .isEqualTo("/owner/inquiries/new");

        refused(owner, "prepareInquiry", "{\"target\": \"OWNER\", \"title\": \"a\", \"content\": \"b\"}");
        refused(employee, "prepareInquiry", "{\"title\": \"  \", \"content\": \"b\"}");
        refused(hq, "prepareInquiry", "{\"title\": \"a\", \"content\": \"b\"}");
        assertThat(count("Inquiry")).isEqualTo(before);
    }

    private static String request(String category, Long targetId, String extra) {
        return "{\"category\": \"%s\", \"title\": \"제목\", \"content\": \"내용\"%s%s}"
                .formatted(category, targetId == null ? "" : ", \"targetId\": " + targetId, extra);
    }

    @Test
    @DisplayName("수정 요청 - 저장하지 않고 작성 창만 채운다. 다른 매장의 재고·발주는 대상으로 쓸 수 없다")
    void changeRequest() throws Exception {
        long before = count("ChangeRequest");

        ToolExecution stock = drafted(employee, "prepareChangeRequest", request("STOCK_CORRECTION", stockId, ""));
        assertThat(prefillOf(stock)).isEqualTo(Map.of("category", "STOCK_CORRECTION", "refType", "STORE_STOCK", "refId", stockId,
                "refLabel", "원두" + suffix, "title", "제목", "content", "내용"));
        assertThat(stock.draft().reviewLink().path()).isEqualTo("/emp/requests");

        ToolExecution issue = drafted(owner, "prepareChangeRequest", request("DELIVERY_ISSUE", receivedOrderId, ", \"issueType\": \"DAMAGED\""));
        assertThat(prefillOf(issue)).containsEntry("refId", receivedOrderId).containsEntry("issueType", "DAMAGED").doesNotContainKey("content");
        assertThat(issue.data().path("leftForUser").asText()).contains("수량");
        assertThat(issue.draft().reviewLink().path()).isEqualTo("/owner/requests");

        refused(employee, "prepareChangeRequest", request("STOCK_CORRECTION", otherStockId, ""));
        refused(employee, "prepareChangeRequest", request("DELIVERY_ISSUE", otherOrderId, ", \"issueType\": \"OTHER\""));
        refused(employee, "prepareChangeRequest", request("DEPOSIT_CHARGE", null, ""));
        refused(owner, "prepareChangeRequest", request("STOCK_CORRECTION", stockId, ""));
        refused(hq, "prepareChangeRequest", request("OTHER", null, ""));
        assertThat(count("ChangeRequest")).isEqualTo(before);
    }

    @Test
    @DisplayName("수정 요청 - 아직 받지 않은 배송의 수량 부족은 신고서 대신 수령 확인 화면으로 안내한다")
    void unreceivedDeliveryGoesToReceipt() throws Exception {
        ToolExecution done = run(employee, "prepareChangeRequest", request("DELIVERY_ISSUE", arrivingOrderId, ", \"issueType\": \"SHORTAGE\""));

        assertThat(done.step().ok()).isTrue();
        assertThat(done.draft()).isNull();
        assertThat(done.links()).singleElement().satisfies(l -> assertThat(l.path()).isEqualTo("/emp/receipts/" + arrivingOrderId));
    }

    @Test
    @DisplayName("문의 답변 초안 - 없을 때만 새로 만들고, 있으면 저장된 것을 준다. 문의는 '읽음'이 되지 않는다")
    void inquiryReply() throws Exception {
        doAnswer(i -> new TransactionTemplate(tm).execute(t -> {
            em.find(Inquiry.class, inquiryId).updateAiAnalysis("배송", "내일 도착합니다");
            return null;
        })).when(aiCsService).processSingleInquiry(inquiryId, hq.userId(), true, null);

        ToolExecution made = drafted(hq, "draftInquiryReply", "{\"inquiryId\": " + inquiryId + "}");
        assertThat(made.data().path("draftAnswer").asText()).isEqualTo("내일 도착합니다");
        assertThat(made.data().path("alreadySaved").asBoolean(true)).isFalse();
        assertThat(made.draft().reviewLink().path()).isEqualTo("/admin/inquiries/" + inquiryId);

        ToolExecution again = drafted(hq, "draftInquiryReply", "{\"inquiryId\": " + inquiryId + "}");
        assertThat(again.data().path("alreadySaved").asBoolean()).isTrue();
        verify(aiCsService).processSingleInquiry(any(), any(), anyBoolean(), any());   // 두 번째는 부르지 않았다
        assertThat(em.createQuery("select i.isRead from Inquiry i where i.id = :id", Boolean.class).setParameter("id", inquiryId).getSingleResult())
                .isFalse();

        refused(owner, "draftInquiryReply", "{\"inquiryId\": " + inquiryId + "}");
        refused(hq, "draftInquiryReply", "{\"inquiryId\": " + ownerInquiryId + "}");
        verify(aiCsService, never()).processSingleInquiry(eq(ownerInquiryId), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("본사 입고 초안 - 만든 것이 있을 때만 초안으로 알리고, 본사만 쓸 수 있다")
    void hqAutoOrder() throws Exception {
        when(aiAutoOrderService.createAutoOrderDraft()).thenReturn(new DraftResult(2, true), new DraftResult(0, false));

        ToolExecution made = drafted(hq, "runHqAutoOrderDraft", "{}");
        assertThat(made.draft().summary()).contains("2건", "계산식");
        assertThat(made.draft().reviewLink().path()).isEqualTo("/admin/inbound");

        ToolExecution none = run(hq, "runHqAutoOrderDraft", "{}");
        assertThat(none.draft()).isNull();
        assertThat(none.links()).hasSize(1);
        refused(owner, "runHqAutoOrderDraft", "{}");
    }
}
