package com.jstudy.inout.sales;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.order.testsupport.OrderJpaTestApplication;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.sales.dto.SupplySalesReport;
import com.jstudy.inout.sales.dto.SupplySalesReport.Goods;
import com.jstudy.inout.sales.service.SupplySalesService;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/** 공급 매출: 무엇을 매출로 세고 무엇을 세지 않는지, 어느 날짜로 세는지, 원가를 모를 때 이익을 어떻게 내는지 */
@DataJpaTest
@ActiveProfiles("jpa-slice")
@ContextConfiguration(classes = OrderJpaTestApplication.class)
@Import({JpaAuditConfig.class, SupplySalesService.class})
class SupplySalesReportTest {

    private static final LocalDate DAY = LocalDate.of(2026, 5, 20);

    @Autowired private SupplySalesService service;
    @Autowired private TestEntityManager em;

    private DepositAccount hapjeong;
    private DepositAccount seongsu;
    private User user;
    private Item beans;
    private Item milk;

    @BeforeEach
    void setUp() {
        hapjeong = account("합정점");
        seongsu = account("성수점");
        user = User.builder().email("emp@test.com").password("pw").name("직원").phone("010-1")
                .birthday(LocalDate.of(1990, 1, 1)).store(hapjeong.getStore()).deleted(false).build();
        em.persist(user);
        ItemCategory category = ItemCategory.builder().categoryName("원두").build();
        em.persist(category);
        beans = item(category, "원두");
        milk = item(category, "우유");
    }

    @Test
    @DisplayName("결제에서 환불을 빼고, 충전과 카드 취소는 매출로 세지 않는다. 기간의 첫날 0시와 마지막 날 밤까지 포함한다")
    void countsPaymentsMinusRefunds() {
        money(hapjeong, TransactionType.PAYMENT, 100_000L, DAY.withDayOfMonth(1).atStartOfDay());
        money(hapjeong, TransactionType.PAYMENT, 50_000L, DAY.atTime(23, 59, 59));
        money(hapjeong, TransactionType.REFUND, 30_000L, DAY.atTime(10, 0));
        money(hapjeong, TransactionType.CHARGE, 900_000L, DAY.atTime(10, 0));
        money(hapjeong, TransactionType.CARD_CANCEL, 70_000L, DAY.atTime(10, 0));
        money(hapjeong, TransactionType.CARD_CANCEL_REVERT, 70_000L, DAY.atTime(10, 0));
        money(hapjeong, TransactionType.PAYMENT, 999L, DAY.plusDays(1).atStartOfDay());   // 다음 날
        money(seongsu, TransactionType.REFUND, 20_000L, DAY.atTime(9, 0));                // 지난달 발주를 이번 달에 환불
        money(seongsu, TransactionType.PAYMENT, 80_000L, LocalDateTime.of(2026, 4, 20, 9, 0));
        money(seongsu, TransactionType.PAYMENT, 5_000L, LocalDateTime.of(2026, 4, 21, 9, 0));   // 비교 기간 밖

        SupplySalesReport report = report(DAY.withDayOfMonth(1), DAY);

        assertThat(report.money()).isEqualTo(new SupplySalesReport.Money(150_000L, 50_000L, 100_000L));
        assertThat(report.previous()).as("지난달 같은 날까지").isEqualTo(
                new SupplySalesReport.Previous(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 20), 80_000L));
        assertThat(report.stores()).extracting(SupplySalesReport.StoreSales::storeName, s -> s.money().net())
                .containsExactly(org.assertj.core.groups.Tuple.tuple("합정점", 120_000L), org.assertj.core.groups.Tuple.tuple("성수점", -20_000L));
    }

    @Test
    @DisplayName("상품별: 승인해 내보낸 매장 발주만 세고, 환불 수량을 빼며, 나간 물건의 원가를 뺀다")
    void itemsAndProfit() {
        OrderDetail shipped = line(beans, 10, OrderDetailStatus.APPROVED, OrderType.STORE_ORDER, 600L, DAY.atTime(9, 0), DAY.atTime(9, 0));
        shipped.addRefunded(2);       // 2개는 못 받아 환불 → 매출 8개
        shipped.addReturnedToHq(1);   // 그중 1개는 창고에 남아 있었다 → 나간 것은 9개
        line(beans, 50, OrderDetailStatus.REJECTED, OrderType.STORE_ORDER, null, null, DAY.atTime(9, 0));
        line(beans, 70, OrderDetailStatus.APPROVED, OrderType.HQ_PURCHASE, 600L, null, DAY.atTime(9, 0));   // 사 오는 것
        line(milk, 3, OrderDetailStatus.APPROVED, OrderType.STORE_ORDER, null, null, DAY.atTime(9, 0));     // 원가를 모른다
        // 품목을 나눠 승인한 발주: 나중 품목을 정하며 발주 처리 시각이 다음 달로 밀려도, 이 품목은 내보낸 달에 남는다
        line(milk, 4, OrderDetailStatus.APPROVED, OrderType.STORE_ORDER, 500L, DAY.atTime(9, 0), LocalDateTime.of(2026, 6, 2, 9, 0));
        em.flush();

        SupplySalesReport report = report(DAY.withDayOfMonth(1), DAY);

        assertThat(report.items()).extracting(SupplySalesReport.ItemSales::itemName, SupplySalesReport.ItemSales::quantity, SupplySalesReport.ItemSales::goods)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("원두", 8L, new Goods(8_000L, 0L, 5_400L, 2_600L)),
                        org.assertj.core.groups.Tuple.tuple("우유", 7L, new Goods(7_000L, 3_000L, 2_000L, 2_000L)));
        assertThat(report.goods()).as("원가를 모르는 3,000원은 이익으로 치지 않는다").isEqualTo(new Goods(15_000L, 3_000L, 7_400L, 4_600L));
    }

    @Test
    @DisplayName("원가를 하나도 모르면 이익은 0원이 아니라 비어 있다. 거래가 없는 기간도 0으로 답한다")
    void unknownProfitAndEmptyPeriod() {
        line(milk, 3, OrderDetailStatus.APPROVED, OrderType.STORE_ORDER, null, null, DAY.atTime(9, 0));
        em.flush();
        assertThat(report(DAY, DAY).goods()).isEqualTo(new Goods(3_000L, 3_000L, null, null));

        SupplySalesReport empty = report(DAY.plusYears(3), DAY.plusYears(3));
        assertThat(empty.money()).isEqualTo(new SupplySalesReport.Money(0, 0, 0));
        assertThat(empty.stores()).isEmpty();
        assertThat(empty.items()).isEmpty();
    }

    @Test
    @DisplayName("월별은 거래가 없던 달도 0으로 채워 이번 달까지 6개월이다")
    void sixMonths() {
        YearMonth now = YearMonth.now();
        money(hapjeong, TransactionType.PAYMENT, 40_000L, now.minusMonths(2).atDay(1).atStartOfDay());
        money(hapjeong, TransactionType.PAYMENT, 77L, now.minusMonths(6).atEndOfMonth().atTime(12, 0));   // 7번째 달
        var months = report(null, null).months();
        assertThat(months).extracting(SupplySalesReport.Month::month).hasSize(6)
                .startsWith(now.minusMonths(5).toString()).endsWith(now.toString());
        assertThat(months).extracting(SupplySalesReport.Month::totalAmount).containsExactly(0L, 0L, 0L, 40_000L, 0L, 0L);
    }

    @Test
    @DisplayName("앞 기간: 한 달 전체는 지난달 전체, 달 중간까지는 지난달 같은 날까지(없는 날이면 말일), 그 밖은 바로 앞 같은 길이")
    void previousPeriod() {
        assertPrevious("2026-03-01", "2026-03-31", "2026-02-01", "2026-02-28");
        assertPrevious("2026-03-01", "2026-03-30", "2026-02-01", "2026-02-28");
        assertPrevious("2026-02-01", "2026-02-28", "2026-01-01", "2026-01-31");
        assertPrevious("2026-01-01", "2026-01-10", "2025-12-01", "2025-12-10");
        assertPrevious("2026-05-10", "2026-05-12", "2026-05-07", "2026-05-09");
        assertPrevious("2026-04-01", "2026-05-31", "2026-01-30", "2026-03-31");
    }

    @Test
    @DisplayName("시작일이 종료일보다 늦거나 1년을 넘으면 거절한다")
    void rejectsBadPeriod() {
        assertThatThrownBy(() -> service.getReport(DAY, DAY.minusDays(1))).isInstanceOf(InoutException.class);
        assertThatThrownBy(() -> service.getReport(DAY, DAY.plusYears(1).plusDays(1))).isInstanceOf(InoutException.class);
        assertThat(service.getReport(DAY, DAY.plusYears(1)).to()).isEqualTo(DAY.plusYears(1));
    }

    private void assertPrevious(String from, String to, String prevFrom, String prevTo) {
        var previous = service.getReport(LocalDate.parse(from), LocalDate.parse(to)).previous();
        assertThat(previous.from()).isEqualTo(prevFrom);
        assertThat(previous.to()).isEqualTo(prevTo);
    }

    private SupplySalesReport report(LocalDate from, LocalDate to) {
        em.flush();
        em.clear();
        return service.getReport(from, to);
    }

    private DepositAccount account(String storeName) {
        Store store = Store.builder().name(storeName).address("서울").build();
        em.persist(store);
        DepositAccount account = DepositAccount.builder().store(store).balance(0L).build();
        em.persist(account);
        return account;
    }

    private Item item(ItemCategory category, String name) {
        Item item = Item.builder().name(name).unitPrice(1_000L).currentStock(100).minStockLevel(10)
                .unitDescription("개").deleted(false).category(category).build();
        em.persist(item);
        return item;
    }

    /** 거래 시각(created_at)은 저장할 때 저절로 적히므로, 저장한 뒤 지난 날짜로 옮긴다 */
    private void money(DepositAccount account, TransactionType type, long amount, LocalDateTime at) {
        DepositHistory history = DepositHistory.builder().depositAccount(account).type(type).amount(amount)
                .description(type.name()).processedBy(1L).balanceAfter(0L).build();
        em.persist(history);
        em.flush();
        em.getEntityManager().createQuery("UPDATE DepositHistory d SET d.createdAt = :at WHERE d.id = :id")
                .setParameter("at", at).setParameter("id", history.getId()).executeUpdate();
    }

    private OrderDetail line(Item item, int qty, OrderDetailStatus status, OrderType type, Long unitCost,
                             LocalDateTime shippedAt, LocalDateTime processedAt) {
        OrderRequest order = OrderRequest.builder().requestUser(user).status(OrderStatus.APPROVED).orderType(type)
                .totalPrice(qty * 1_000L).requestDate(processedAt).processDate(processedAt)
                .receiverName("직원").receiverPhone("010-1").destinationAddress("서울").build();
        em.persist(order);
        OrderDetail detail = OrderDetail.builder().orderRequest(order).item(item).requestQuantity(qty)
                .itemPriceSnapshot(1_000L).status(status).unitCost(unitCost).shippedAt(shippedAt).build();
        em.persist(detail);
        return detail;
    }
}
