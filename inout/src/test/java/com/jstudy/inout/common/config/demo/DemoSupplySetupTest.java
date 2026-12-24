package com.jstudy.inout.common.config.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.common.config.DummyDataService;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.contract.dto.ContractTerms;
import com.jstudy.inout.contract.entity.WorkContract;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.entity.CardCharge;
import com.jstudy.inout.payment.entity.CardChargeCancel;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StoreStockHistory;
import com.jstudy.inout.stock.entity.Vendor;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.VendorRepository;
import jakarta.persistence.EntityManager;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 데모 공급 구조. demo 프로필로 빈 DB에 서버를 켜서 전체 데모 데이터를 실제로 만든 뒤 확인한다.
 */
@SpringBootTest(properties = "app.upload.path=build/tmp/demo-uploads")
@ActiveProfiles({"test", "demo"})
@DirtiesContext
class DemoSupplySetupTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private DemoSupplySetup setup;
    @Autowired private ItemRepository itemRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private DepositHistoryRepository depositHistoryRepository;
    @Autowired private StoreStockHistoryRepository storeStockHistoryRepository;
    @Autowired private StockCountSheetRepository sheetRepository;
    @Autowired private DummyDataService dummyDataService;
    @Autowired private DemoDataGenerator generator;
    @Autowired private EntityManager em;
    @Autowired private PlatformTransactionManager transactionManager;

    @Test
    @DisplayName("데모 데이터: 상품 64종이 공장 3곳·협력사 2곳에 나뉘고, 지금 DB에 더하기는 없는 것만 더하며 재고·직접 등록한 상품을 건드리지 않는다")
    void demoSupply() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        assertThat(orderRepository.count()).as("전체 데모 데이터가 만들어짐").isGreaterThan(50);

        tx.executeWithoutResult(s -> {
            List<Item> items = itemRepository.findAll();
            assertThat(items).hasSize(64);
            assertThat(vendorRepository.findAll()).extracting(Vendor::getName).containsExactlyInAnyOrder(
                    "인아웃 파주 공장", "인아웃 인천 공장", "인아웃 평택 공장", "(주)그린서플라이", "(주)새벽콜드체인");
            Map<String, Long> byFactory = items.stream().filter(i -> i.getFactory() != null)
                    .collect(Collectors.groupingBy(i -> i.getFactory().getName(), Collectors.counting()));
            assertThat(byFactory).containsOnly(Map.entry("인아웃 파주 공장", 12L), Map.entry("인아웃 인천 공장", 14L), Map.entry("인아웃 평택 공장", 21L));
            assertThat(items).allSatisfy(i -> {
                String category = i.getCategory().getCategoryName();
                boolean packaging = List.of("포장재", "소모품").contains(category);
                assertThat(i.getVendor().getName()).isEqualTo(packaging ? "(주)그린서플라이" : "(주)새벽콜드체인");
                assertThat(i.getFactory() == null).isEqualTo(packaging || "유제품".equals(category));
            });
        });

        // 지금 DB에 더하기: 상품 하나가 없고, 공급처와 재고가 바뀌었고, 직접 만든 상품이 있는 상태
        long[] mine = new long[1];
        tx.executeWithoutResult(s -> {
            Item renamed = find("플레인 스콘 (20입)");
            renamed.updateInfo("이름 바꾼 스콘", renamed.getCategory(), renamed.getUnitPrice(), renamed.getMinStockLevel(), renamed.getUnitDescription(), renamed.getDescription(), renamed.getImageUrl());
            Item cup = find("핫컵 12oz (1,000개)");
            cup.assignFactory(vendorRepository.findByName("인아웃 인천 공장").orElseThrow());
            cup.addStock(7);
            mine[0] = itemRepository.save(Item.builder().name("직접 만든 상품").category(categoryRepository.findAll().get(0))
                    .unitPrice(1L).currentStock(3).minStockLevel(1).deleted(false).build()).getItemId();
            vendorRepository.save(Vendor.builder().name(DemoCatalog.RETIRED_VENDOR).leadTimeDays(5).build());
        });
        int cupStock = find("핫컵 12oz (1,000개)").getCurrentStock();

        DemoSupplySetup.Result first = setup.apply();
        assertThat(first).isEqualTo(new DemoSupplySetup.Result(0, 1, 63, true));   // 이름이 바뀐 스콘 자리에 하나 더, 쓰지 않는 협력사는 삭제
        tx.executeWithoutResult(s -> {
            assertThat(find("핫컵 12oz (1,000개)").getFactory()).isNull();
            assertThat(find("핫컵 12oz (1,000개)").getCurrentStock()).isEqualTo(cupStock);
            Item own = itemRepository.findById(mine[0]).orElseThrow();
            assertThat(own.getVendor()).isNull();
            assertThat(own.getCurrentStock()).isEqualTo(3);
        });
        assertThat(setup.apply()).as("다시 실행해도 더하지 않음").isEqualTo(new DemoSupplySetup.Result(0, 0, 64, false));
    }

    @Test
    @DisplayName("데모 예치금 거래는 날짜 순서대로 잔액이 이어지고, 마지막 잔액이 계좌 잔액과 같다")
    void demoDepositBalances() {
        new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
            Map<Long, List<DepositHistory>> byAccount = depositHistoryRepository.findAll().stream()
                    .sorted(Comparator.comparing(DepositHistory::getCreatedAt).thenComparing(DepositHistory::getId))
                    .collect(Collectors.groupingBy(h -> h.getDepositAccount().getId()));
            assertThat(byAccount).hasSize(5);
            byAccount.values().forEach(histories -> {
                long balance = 0;
                for (DepositHistory h : histories) {
                    balance += h.getType() == TransactionType.PAYMENT ? -h.getAmount() : h.getAmount();
                    assertThat(h.getBalanceAfter()).as("%s %s", h.getCreatedAt(), h.getDescription()).isEqualTo(balance);
                }
                assertThat(balance).isEqualTo(histories.get(0).getDepositAccount().getBalance());
            });
        });
    }

    @Test
    @DisplayName("데모 매장 재고 이력은 남긴 순서와 날짜 순서가 같고, 처리 후 수량이 지금 재고까지 이어진다")
    void demoStoreStockHistory() {
        new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
            Map<Long, List<StoreStockHistory>> byStock = storeStockHistoryRepository.findAll().stream()
                    .sorted(Comparator.comparing(StoreStockHistory::getId))
                    .collect(Collectors.groupingBy(h -> h.getStoreStock().getId()));
            assertThat(byStock).hasSizeGreaterThan(20);
            byStock.values().forEach(histories -> {
                assertThat(histories).extracting(StoreStockHistory::getCreatedAt).isSorted();
                int quantity = 0;
                for (StoreStockHistory h : histories) {
                    quantity += h.getChangeQty();
                    assertThat(h.getResultQty()).isEqualTo(quantity).isNotNegative();
                }
                assertThat(quantity).isEqualTo(histories.get(0).getStoreStock().getQuantity());
            });
            assertThat(sheetRepository.count()).as("매장 5곳 × 실사표 4장").isEqualTo(20);
        });
    }

    @Test
    @DisplayName("밤 12시에 다시 만들면 서버를 켠 날이 아니라 그날 기준으로 만들어지고, 매장마다 오늘 발주가 있다")
    void regenerateAtMidnight() {
        LocalDateTime midnight = LocalDate.now().plusDays(3).atStartOfDay().plusSeconds(1);
        dummyDataService.clearAllData();
        new TransactionTemplate(transactionManager).executeWithoutResult(s -> generator.generate(midnight));

        assertThat(orderRepository.findAll()).extracting(OrderRequest::getRequestDate)
                .allMatch(d -> !d.isAfter(midnight))
                .filteredOn(d -> d.toLocalDate().equals(midnight.toLocalDate())).hasSize(10);   // 매장 5곳 × 결제한 발주·직원 기안
        demoDepositBalances();
        demoStoreStockHistory();
    }

    @Test
    @DisplayName("카드 충전·취소와 근로계약서가 있어도 데모 데이터를 새로 만든다 (외래 키 때문에 500으로 실패하던 문제)")
    void regenerateWithCardChargeAndContract() {
        new TransactionTemplate(transactionManager).executeWithoutResult(s -> {
            User worker = em.createQuery("select u from User u where u.email = 'emp1@test.com'", User.class).getSingleResult();
            CardCharge charge = CardCharge.builder().orderId("demo-reset-test").store(worker.getStore()).user(worker).amount(10_000L).build();
            em.persist(charge);
            em.persist(CardChargeCancel.builder().cardCharge(charge).requester(worker).amount(10_000L).reason("시험").build());
            ContractTerms terms = new ContractTerms(null, null, null, null, null,
                    List.of(new ContractTerms.Shift(DayOfWeek.MONDAY, LocalTime.of(9, 0), LocalTime.of(13, 0), 30)),
                    null, null, null, null, null, null, null, false, false, false, false, null);
            WorkContract first = WorkContract.draft(worker, terms, null);
            em.persist(first);
            em.persist(WorkContract.draft(worker, terms, first));
        });

        dummyDataService.clearAllData();
        dummyDataService.generateDummyData();

        assertThat(em.createQuery("select count(c) from CardCharge c", Long.class).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(c) from WorkContract c", Long.class).getSingleResult()).isZero();
        assertThat(orderRepository.count()).isGreaterThan(50);
    }

    private Item find(String name) {
        return itemRepository.findAll().stream().filter(i -> i.getName().equals(name)).findFirst().orElseThrow();
    }
}
