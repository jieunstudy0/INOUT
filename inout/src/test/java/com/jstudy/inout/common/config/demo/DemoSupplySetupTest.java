package com.jstudy.inout.common.config.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.Vendor;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.VendorRepository;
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
 * (SQL 문자열이 테이블을 찾도록 이 테스트만 이름 대소문자를 구분하지 않는 별도 DB를 쓴다)
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:demosupply;MODE=MySQL;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.properties.hibernate.globally_quoted_identifiers_skip_column_definitions=true",
        "app.upload.path=build/tmp/demo-uploads"
})
@ActiveProfiles({"test", "demo"})
@DirtiesContext
class DemoSupplySetupTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private DemoSupplySetup setup;
    @Autowired private ItemRepository itemRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private OrderRequestRepository orderRepository;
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

    private Item find(String name) {
        return itemRepository.findAll().stream().filter(i -> i.getName().equals(name)).findFirst().orElseThrow();
    }
}
