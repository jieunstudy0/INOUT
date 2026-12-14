package com.jstudy.inout.sales.service;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.sales.dto.SupplySalesReport;
import com.jstudy.inout.sales.dto.SupplySalesReport.Goods;
import com.jstudy.inout.sales.dto.SupplySalesReport.ItemSales;
import com.jstudy.inout.sales.dto.SupplySalesReport.Money;
import com.jstudy.inout.sales.dto.SupplySalesReport.Month;
import com.jstudy.inout.sales.dto.SupplySalesReport.Previous;
import com.jstudy.inout.sales.dto.SupplySalesReport.StoreSales;
import com.jstudy.inout.sales.repository.SupplySalesRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 본사가 매장에 상품을 공급하고 받은 돈 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SupplySalesService {

    private static final int MONTHS = 6;
    private static final int MAX_DAYS = 366;

    private final SupplySalesRepository repository;

    /** from·to를 모두 비우면 이번 달 1일부터 오늘까지. 두 날짜 모두 포함한다 */
    public SupplySalesReport getReport(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now();
        LocalDate start = from == null ? today.withDayOfMonth(1) : from;
        LocalDate end = to == null ? today : to;
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) >= MAX_DAYS) {
            throw new InoutException(ErrorCode.INVALID_SALES_PERIOD);
        }
        Period before = previousOf(start, end);
        SupplySalesRepository.Money now = sum(start, end);
        SupplySalesRepository.Money prev = sum(before.from(), before.to());
        List<ItemSales> items = items(start, end);
        return new SupplySalesReport(start, end, Money.of(now.getPaid(), now.getRefunded()),
                new Previous(before.from(), before.to(), Money.of(prev.getPaid(), prev.getRefunded()).net()),
                months(today), stores(start, end), total(items), items);
    }

    record Period(LocalDate from, LocalDate to) {
    }

    /**
     * 비교할 앞 기간. 1일부터 시작하는 한 달 안의 기간은 지난달의 같은 날짜까지, 한 달 전체는 지난달 전체와 비교한다
     * (이번 달 13일까지를 지난달 전체와 비교하면 늘 줄어든 것처럼 보인다). 그 밖에는 바로 앞의 같은 길이.
     */
    static Period previousOf(LocalDate from, LocalDate to) {
        YearMonth month = YearMonth.from(from);
        if (from.getDayOfMonth() == 1 && month.equals(YearMonth.from(to))) {
            YearMonth last = month.minusMonths(1);
            boolean whole = to.equals(month.atEndOfMonth());
            return new Period(last.atDay(1), whole ? last.atEndOfMonth()
                    : last.atDay(Math.min(to.getDayOfMonth(), last.lengthOfMonth())));
        }
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        return new Period(from.minusDays(days), from.minusDays(1));
    }

    private SupplySalesRepository.Money sum(LocalDate from, LocalDate to) {
        return repository.sumMoney(from.atStartOfDay(), to.plusDays(1).atStartOfDay());
    }

    /** 거래가 없던 달도 0으로 넣어 6개월을 채운다 */
    private List<Month> months(LocalDate today) {
        YearMonth first = YearMonth.from(today).minusMonths(MONTHS - 1);
        Map<YearMonth, Long> net = new HashMap<>();
        repository.sumMoneyByMonth(first.atDay(1).atStartOfDay(), today.plusDays(1).atStartOfDay())
                .forEach(m -> net.put(YearMonth.of(m.getYear(), m.getMonth()), Money.of(m.getPaid(), m.getRefunded()).net()));
        return IntStream.range(0, MONTHS).mapToObj(first::plusMonths)
                .map(m -> new Month(m.toString(), net.getOrDefault(m, 0L))).toList();
    }

    private List<StoreSales> stores(LocalDate from, LocalDate to) {
        return repository.sumMoneyByStore(from.atStartOfDay(), to.plusDays(1).atStartOfDay()).stream()
                .map(s -> new StoreSales(s.getStoreId(), s.getStoreName() == null ? "매장 미지정" : s.getStoreName(),
                        Money.of(s.getPaid(), s.getRefunded())))
                .sorted(Comparator.comparingLong((StoreSales s) -> s.money().net()).reversed())
                .toList();
    }

    private static Goods total(List<ItemSales> items) {
        long amount = 0;
        long known = 0;
        Long cost = null;
        for (ItemSales i : items) {
            Goods g = i.goods();
            amount += g.amount();
            known += g.amount() - g.unknownAmount();
            if (g.cost() != null) {
                cost = (cost == null ? 0 : cost) + g.cost();
            }
        }
        return Goods.of(amount, known, cost);
    }

    private List<ItemSales> items(LocalDate from, LocalDate to) {
        return repository.sumShippedByItem(from.atStartOfDay(), to.plusDays(1).atStartOfDay()).stream()
                .map(i -> new ItemSales(i.getItemId(), i.getItemName(), i.getUnit(), i.getQuantity(),
                        Goods.of(i.getAmount(), i.getKnownAmount(), i.getCost())))
                .sorted(Comparator.comparingLong((ItemSales i) -> i.goods().amount()).reversed().thenComparing(ItemSales::itemName))
                .toList();
    }
}
