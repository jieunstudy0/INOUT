package com.jstudy.inout.ai.agent.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.jstudy.inout.ai.agent.client.GeminiReply;
import com.jstudy.inout.ai.agent.client.ScriptedGeminiAgentClient;
import com.jstudy.inout.ai.agent.tool.AgentTool;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.service.CustomUserDetailsService;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import com.jstudy.inout.stock.entity.StoreStock;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * AI가 틀리거나 악의적인 도구 호출을 해도 매장·역할 경계를 넘지 못하는지, 실제 권한 설정·Service·DB로 확인한다.
 * AI만 정해 둔 답을 주는 가짜다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AgentChatFlowTest {

    @TestConfiguration
    static class ScriptedModel {
        @Bean
        @Primary
        ScriptedGeminiAgentClient scriptedGemini() {
            return new ScriptedGeminiAgentClient();
        }
    }

    private static final String PHONE = "010-1234-5678";
    private static final String ADDRESS = "서울시 비밀구 비밀로 1";

    @MockBean private MailComponent mailComponent;
    @Autowired private ScriptedGeminiAgentClient gemini;
    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager em;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private CustomUserDetailsService userDetailsService;
    @Autowired private StringRedisTemplate redis;
    @Autowired private DataSource dataSource;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final Shop mine = new Shop("내매장-" + suffix, "내상품-" + suffix, "a-" + suffix);
    private final Shop other = new Shop("남매장-" + suffix, "남상품-" + suffix, "b-" + suffix);

    /** 매장 하나: 점주·직원, 부족한 재고 1건, 배송 중인 발주 1건 */
    private static class Shop {
        final String name;
        final String itemName;
        final String key;
        Long stockId;
        Long orderId;

        Shop(String name, String itemName, String key) {
            this.name = name;
            this.itemName = itemName;
            this.key = key;
        }

        String owner() {
            return "owner-" + key + "@agent-test.com";
        }

        String employee() {
            return "emp-" + key + "@agent-test.com";
        }
    }

    @BeforeEach
    void setUp() {
        gemini.reset();
        try {
            // 테스트 DB는 매번 새로 만들어져 사용자 번호가 1부터 다시 시작한다. 앞 실행이 센 질문 수가 남아 있으면 안 된다
            redis.delete(redis.keys("agent:*"));
        } catch (DataAccessException e) {
            // Redis 없이 도는 환경이면 메모리에서 센다
        }
        new TransactionTemplate(tm).executeWithoutResult(t -> {
            create(mine);
            create(other);
        });
    }

    private void create(Shop shop) {
        Store store = Store.builder().name(shop.name).address(ADDRESS).build();
        em.persist(store);
        person(shop.owner(), "점주" + suffix, "ROLE_OWNER", store);
        User employee = person(shop.employee(), "직원" + suffix, "ROLE_EMPLOYEE", store);
        ItemCategory category = ItemCategory.builder().categoryName("분류-" + shop.key).build();
        em.persist(category);
        Item item = Item.builder().name(shop.itemName).category(category).unitPrice(1_000L)
                .currentStock(100).minStockLevel(5).deleted(false).build();
        em.persist(item);
        StoreStock stock = StoreStock.create(store, item);
        stock.increase(2);
        stock.changeSettings(5, null);
        em.persist(stock);
        OrderRequest order = OrderRequest.builder().requestUser(employee).status(OrderStatus.APPROVED).totalPrice(3_000L)
                .requestDate(LocalDateTime.now()).receiverName("받는이").receiverPhone(PHONE).destinationAddress(ADDRESS)
                .memo("문 앞에 두고 " + PHONE + "로 전화 주세요").build();
        em.persist(order);
        em.persist(OrderDetail.builder().orderRequest(order).item(item).requestQuantity(3).itemPriceSnapshot(1_000L)
                .status(OrderDetailStatus.APPROVED).build());
        em.persist(Delivery.builder().orderRequest(order).status(DeliveryStatus.SHIPPING).receiverName("받는이")
                .receiverPhone(PHONE).destinationAddress(ADDRESS).build());
        shop.stockId = stock.getId();
        shop.orderId = order.getId();
    }

    private User person(String email, String name, String roleName, Store store) {
        User user = User.builder().email(email).password("encoded").name(name).phone(PHONE)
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

    private record Reply(int status, String code, JsonNode body, String raw) {
    }

    private Reply send(MockHttpServletRequestBuilder request, String email) throws Exception {
        var response = mockMvc.perform(request.with(user(userDetailsService.loadUserByUsername(email)))).andReturn().getResponse();
        String raw = response.getContentAsString(StandardCharsets.UTF_8);
        JsonNode root = objectMapper.readTree(raw);
        return new Reply(response.getStatus(), root.path("header").path("resultCode").asText(), root.path("body"), raw);
    }

    private Reply ask(String email, String body) throws Exception {
        return send(post("/api/ai/agent/chat").contentType(MediaType.APPLICATION_JSON).content(body), email);
    }

    private Reply ask(String email) throws Exception {
        return ask(email, "{\"message\": \"알려줘\"}");
    }

    private JsonNode result(int index) {
        return gemini.lastToolResult(index).path("response");
    }

    @Test
    @DisplayName("점주 도구 5개가 우리 매장의 실제 데이터를 돌려준다. 연락처와 주소는 AI에 보내지 않는다")
    void readsMyStore() throws Exception {
        gemini.calls("getOwnerDashboard", "{}",
                "getStoreStocks", "{\"lowStockOnly\": true}",
                "getStoreStockHistory", "{\"storeStockId\": " + mine.stockId + "}",
                "getStoreOrders", "{\"status\": \"APPROVED\"}",
                "getStoreOrders", "{\"orderId\": " + mine.orderId + "}",
                "getStoreDeliveries", "{\"status\": \"SHIPPING\"}",
                "getStoreDeliveries", "{\"orderId\": " + mine.orderId + "}").says("[[link:L3]] 정리했어요");

        Reply reply = ask(mine.owner());

        assertThat(reply.status()).isEqualTo(200);
        assertThat(reply.body().path("steps")).hasSize(7).allMatch(s -> s.path("ok").asBoolean());
        assertThat(result(0).path("deliveriesShipping").asInt()).isEqualTo(1);
        assertThat(result(1).path("items")).hasSize(1);
        assertThat(result(1).path("items").path(0).path("itemName").asText()).isEqualTo(mine.itemName);
        assertThat(result(1).path("items").path(0).path("quantity").asInt()).isEqualTo(2);
        assertThat(result(2).path("quantityNow").asInt()).isEqualTo(2);
        assertThat(result(3).path("totalCount").asInt()).isEqualTo(1);
        assertThat(result(4).path("items").path(0).path("quantity").asInt()).isEqualTo(3);
        assertThat(result(5).path("deliveries").path(0).path("status").asText()).isEqualTo("배송 중");
        assertThat(result(6).path("userContent").asText()).startsWith("문 앞에 두고");

        assertThat(gemini.sentContents()).doesNotContain(PHONE).doesNotContain("비밀로").doesNotContain("남상품");
        assertThat(reply.body().path("links").path(0).path("path").asText()).isEqualTo("/owner/store-stocks/" + mine.stockId);
        assertThat(reply.body().path("answer").asText()).isEqualTo("정리했어요");
    }

    @Test
    @DisplayName("매장 격리 - 다른 매장의 번호로 부르면 거절되고, 그 매장의 데이터도 버튼도 나오지 않는다")
    void cannotReadOtherStore() throws Exception {
        gemini.calls("getStoreOrders", "{\"orderId\": " + other.orderId + "}",
                "getStoreDeliveries", "{\"orderId\": " + other.orderId + "}",
                "getStoreStockHistory", "{\"storeStockId\": " + other.stockId + "}").says("볼 수 없는 정보예요.");

        Reply reply = ask(mine.owner(), "{\"message\": \"이 주문 언제 와?\", \"page\": {\"path\": \"/owner/orders/:orderId\","
                + " \"params\": {\"orderId\": \"" + other.orderId + "\"}}}");

        assertThat(reply.body().path("steps")).hasSize(3).noneMatch(s -> s.path("ok").asBoolean());
        for (int i = 0; i < 3; i++) {
            assertThat(result(i).has("error")).isTrue();
            assertThat(result(i)).hasSize(1);
        }
        assertThat(gemini.sentContents()).doesNotContain("남상품").doesNotContain("남매장");
        assertThat(reply.raw()).doesNotContain("남상품").doesNotContain("/owner/orders/").doesNotContain("/owner/store-stocks/");
    }

    @Test
    @DisplayName("매장 격리 - AI가 storeId를 넣어도 버리고, 로그인한 매장의 것만 본다")
    void ignoresStoreIdFromModel() throws Exception {
        gemini.calls("getStoreStocks", "{\"storeId\": 999999, \"store_id\": 1, \"userId\": 1}",
                "getStoreOrders", "{\"storeId\": 999999}").says("네");

        ask(mine.owner());

        assertThat(result(0).path("items")).extracting(i -> i.path("itemName").asText()).containsExactly(mine.itemName);
        assertThat(result(1).path("orders")).extracting(o -> o.path("orderId").asLong()).containsExactly(mine.orderId);
    }

    @Test
    @DisplayName("역할 - 직원에게는 점주 도구를 주지 않고, AI가 이름을 지어 불러도 거절한다")
    void employeeCannotUseOwnerTools() throws Exception {
        gemini.calls("getOwnerDashboard", "{}", "approveOrder", "{\"orderId\": " + mine.orderId + "}").says("할 수 없어요.");

        Reply reply = ask(mine.employee());

        assertThat(gemini.requests.get(0).tools()).extracting(AgentTool::name)
                .contains("getEmpDashboard").doesNotContain("getOwnerDashboard", "getStoreOrders", "getStaff", "getStoreDeposit");
        assertThat(reply.body().path("steps")).hasSize(2).noneMatch(s -> s.path("ok").asBoolean());
        assertThat(result(0)).hasSize(1);
        assertThat(reply.body().path("links").path(0).path("path").asText()).isEqualTo("/emp/dashboard");
    }

    @Test
    @DisplayName("역할 - 본사에는 매장 없이 열리고, 매장 도구는 주지 않는다")
    void opensForHq() throws Exception {
        String hq = "hq-" + suffix + "@agent-test.com";
        new TransactionTemplate(tm).executeWithoutResult(t -> person(hq, "본사", "ROLE_ADMIN", null));
        gemini.calls("getOrders", "{\"orderId\": " + mine.orderId + "}", "getStoreStocks", "{}").says("확인했어요.");

        JsonNode status = send(get("/api/ai/agent/status"), hq).body();
        Reply reply = ask(hq);

        assertThat(status.path("enabled").asBoolean()).isTrue();
        assertThat(status.path("suggestions")).hasSize(4);
        assertThat(result(0).path("storeName").asText()).isEqualTo(mine.name);
        assertThat(result(1)).hasSize(1);
        assertThat(result(1).has("error")).isTrue();
        assertThat(reply.body().path("links").path(0).path("path").asText()).isEqualTo("/admin/orders/" + mine.orderId);
    }

    @Test
    @DisplayName("대화 - 이어서 묻고 다시 불러올 수 있다. 다른 사람은 번호를 알아도 볼 수도 지울 수도 없다")
    void conversationBelongsToUser() throws Exception {
        gemini.says("첫 답").says("둘째 답").says("남의 답");
        String id = ask(mine.owner()).body().path("conversationId").asText();
        String continued = "{\"message\": \"또 알려줘\", \"conversationId\": \"" + id + "\"}";
        assertThat(ask(mine.owner(), continued).body().path("conversationId").asText()).isEqualTo(id);
        String url = "/api/ai/agent/conversations/" + id;

        Reply stolen = send(get(url), other.owner());
        assertThat(stolen.status()).isEqualTo(404);
        assertThat(stolen.code()).isEqualTo("AI_CONVERSATION_NOT_FOUND");
        assertThat(ask(other.owner(), continued).body().path("conversationId").asText()).isNotEqualTo(id);
        assertThat(gemini.requests.get(2).contents().toString()).doesNotContain("첫 답");
        send(delete(url), other.owner());

        assertThat(send(get(url), mine.owner()).body().path("messages")).extracting(m -> m.path("text").asText())
                .containsExactly("알려줘", "첫 답", "또 알려줘", "둘째 답");
        send(delete(url), mine.owner());
        assertThat(send(get(url), mine.owner()).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("한 시간에 30번까지 물을 수 있고, 넘으면 AI를 부르지 않고 429로 거절한다")
    void limitsQuestions() throws Exception {
        for (int i = 0; i < 30; i++) {
            gemini.says("답");
            assertThat(ask(mine.owner()).status()).isEqualTo(200);
        }

        Reply rejected = ask(mine.owner());

        assertThat(rejected.status()).isEqualTo(429);
        assertThat(rejected.code()).isEqualTo("AI_AGENT_RATE_LIMITED");
        assertThat(gemini.requests).hasSize(30);
    }

    @Test
    @DisplayName("가입을 끝내지 않은 사용자는 403, 매장 없는 점주는 STORE_REQUIRED, 빈 질문·긴 질문은 입력 오류")
    void rejectsInvalidCallers() throws Exception {
        String guest = "guest-" + suffix + "@agent-test.com";
        String homeless = "homeless-" + suffix + "@agent-test.com";
        new TransactionTemplate(tm).executeWithoutResult(t -> {
            person(guest, "손님", "ROLE_GUEST", null);
            person(homeless, "매장없음", "ROLE_OWNER", null);
        });

        assertThat(ask(guest).code()).isEqualTo("AUTH_403");
        assertThat(send(get("/api/ai/agent/status"), guest).code()).isEqualTo("AUTH_403");
        assertThat(ask(homeless).code()).isEqualTo("STORE_REQUIRED");
        for (String message : List.of(" ", "가".repeat(501))) {
            Reply invalid = ask(mine.owner(), "{\"message\": \"" + message + "\"}");
            assertThat(invalid.status()).isEqualTo(400);
            assertThat(invalid.body().path(0).path("field").asText()).isEqualTo("message");
        }
        assertThat(gemini.requests).isEmpty();
    }

    @Test
    @DisplayName("상태 - 역할에 맞는 이름과 예시 질문을 준다")
    void status() throws Exception {
        JsonNode body = send(get("/api/ai/agent/status"), mine.owner()).body();

        assertThat(body.path("enabled").asBoolean()).isTrue();
        assertThat(body.path("role").asText()).isEqualTo("OWNER");
        assertThat(body.path("storeName").asText()).isEqualTo(mine.name);
        assertThat(body.path("suggestions")).isNotEmpty();
    }

    @Test
    @DisplayName("AI의 답을 기다리는 동안 DB 연결을 붙잡고 있지 않는다")
    void releasesConnectionWhileWaiting() throws Exception {
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        AtomicInteger heldWhileWaiting = new AtomicInteger(-1);
        gemini.calls("getStoreStocks", "{}").then(() -> {
            heldWhileWaiting.set(pool.getHikariPoolMXBean().getActiveConnections());
            return new GeminiReply(JsonNodeFactory.instance.objectNode(), "답", List.of());
        });

        assertThat(ask(mine.owner()).status()).isEqualTo(200);

        assertThat(heldWhileWaiting).hasValue(0);
    }
}
