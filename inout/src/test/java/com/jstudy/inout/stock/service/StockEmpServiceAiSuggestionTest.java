package com.jstudy.inout.stock.service;

import com.jstudy.inout.stock.dto.emp.AiStockSuggestionResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

/** 장바구니 추천은 우리 매장 재고로 계산하고, 본사에 남은 수량을 넘지 않는다 */
@SpringBootTest
@ActiveProfiles("test")
class StockEmpServiceAiSuggestionTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private StockEmpService stockEmpService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private StoreStockRepository storeStockRepository;
    @Autowired private StoreStockHistoryRepository historyRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private StockCountSheetRepository sheetRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private DeliveryRepository deliveryRepository;

    private StoreStockFixture f;
    private Store store;
    private Store otherStore;
    private User employee;
    private User otherEmployee;

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        store = f.store("추천매장");
        otherStore = f.store("추천다른매장");
        employee = f.user(store, "sug-emp");
        otherEmployee = f.user(otherStore, "sug-other");
    }

    @AfterEach
    void tearDown() {
        f.cleanUp();
    }

    private List<AiStockSuggestionResponse> suggest() {
        return stockEmpService.getAiStockSuggestions(employee.getId(), 30);
    }

    @Test
    @DisplayName("우리 매장에 부족한 상품만 추천한다. 본사나 다른 매장에 부족한 것은 추천하지 않는다")
    void onlyOurStoreShortage() {
        Item low = f.item("우리매장부족", 100);
        Item hqLow = f.item("본사만부족", 1);
        Item otherLow = f.item("옆매장부족", 100);
        f.storeStock(store, low, 1, 4, null);
        f.storeStock(store, hqLow, 20, 4, null);
        f.storeStock(store, otherLow, 20, 4, null);
        f.storeStock(otherStore, otherLow, 0, 4, null);

        assertThat(suggest()).singleElement().satisfies(s -> {
            assertThat(s.getItemId()).isEqualTo(low.getItemId());
            assertThat(s.getCurrentStock()).isEqualTo(1);
            assertThat(s.getRecommendQty()).isEqualTo(4);   // 쓴 기록이 없으면 안전재고 4를 1개 넘길 만큼만
        });
    }

    @Test
    @DisplayName("본사에 남은 수량까지만 추천하고, 본사에 없으면 추천하지 않는다 (추천대로 신청하면 거절되던 문제)")
    void neverMoreThanHqStock() {
        Item few = f.item("본사세개", 3);
        Item none = f.item("본사없음", 0);
        f.storeStock(store, few, 0, 10, null);
        f.storeStock(store, none, 0, 10, null);

        assertThat(suggest()).singleElement().satisfies(s -> {
            assertThat(s.getItemId()).isEqualTo(few.getItemId());
            assertThat(s.getRecommendQty()).isEqualTo(3);
            assertThat(s.getReason()).contains("본사에 남은 3개");
        });
    }

    @Test
    @DisplayName("아직 받지 않은 우리 매장 발주는 빼고 계산한다. 이미 받은 발주와 다른 매장 발주는 빼지 않는다")
    void subtractsOpenOrders() {
        Item partly = f.item("일부오는중", 100);
        Item enough = f.item("넉넉히오는중", 100);
        f.storeStock(store, partly, 0, 5, null);
        f.storeStock(store, enough, 0, 5, null);
        f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(partly, enough), List.of(3, 10));
        f.receivedOrder(employee, List.of(partly), List.of(50));
        f.shippedOrder(otherEmployee, DeliveryStatus.SHIPPING, List.of(partly), List.of(50));

        assertThat(suggest()).singleElement().satisfies(s -> {
            assertThat(s.getItemId()).isEqualTo(partly.getItemId());
            assertThat(s.getIncomingQty()).isEqualTo(3);
            assertThat(s.getRecommendQty()).isEqualTo(3);
        });
    }

    @Test
    @DisplayName("안전재고보다 많아도 최근 7일 사용 속도로 3일 안에 떨어지면 7일 쓸 만큼까지 추천한다")
    void runsOutSoon() {
        Item fast = f.item("빨리씀", 100);
        Item slow = f.item("천천히씀", 100);
        StoreStock fastStock = f.storeStock(store, fast, 3, 0, null);
        StoreStock slowStock = f.storeStock(store, slow, 3, 0, null);
        for (int i = 0; i < 7; i++) {
            f.useRecord(fastStock, employee);
        }
        f.useRecord(slowStock, employee);

        assertThat(suggest()).singleElement().satisfies(s -> {
            assertThat(s.getItemId()).isEqualTo(fast.getItemId());
            assertThat(s.getRecentUsedQty()).isEqualTo(7);
            assertThat(s.getRecommendQty()).isEqualTo(4);
        });
    }

    @Test
    @DisplayName("안전재고에 최근 7일 사용량을 더한 만큼까지만 채운다. 8일 전에 쓴 것은 세지 않는다")
    void fillsSafetyStockPlusWeeklyUse() {
        Item item = f.item("보통", 100);
        StoreStock stock = f.storeStock(store, item, 2, 4, null);
        for (int i = 0; i < 3; i++) {
            f.useRecord(stock, employee);
        }
        jdbc.update("UPDATE store_stock_history SET created_at = ? WHERE store_stock_id = ? ORDER BY history_id LIMIT 1",
                Timestamp.valueOf(LocalDateTime.now().minusDays(8)), stock.getId());

        assertThat(suggest()).singleElement().satisfies(s -> {
            assertThat(s.getRecentUsedQty()).isEqualTo(2);
            assertThat(s.getRecommendQty()).isEqualTo(4);   // 4 + 2 - 2
        });
    }

    @Test
    @DisplayName("소속 매장이 없으면 STORE_REQUIRED")
    void storeRequired() {
        User noStore = f.user(null, "sug-none");

        assertThatThrownBy(() -> stockEmpService.getAiStockSuggestions(noStore.getId(), 8))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.STORE_REQUIRED);
    }
}
