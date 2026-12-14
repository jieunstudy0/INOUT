package com.jstudy.inout.ai.agent.tool.admin;

import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 운영 현황 집계. AiInsightService가 리포트에 쓰는 것과 같은 조회를 쓰되, 그 Service는 건드리지 않는다 */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OperationsReader {

    private static final int TOP_STORES = 5;

    private final OrderRequestRepository orderRequestRepository;
    private final ItemRepository itemRepository;

    record Month(String month, long orderWon) {
    }

    record StoreOrders(String storeName, long orderCount) {
    }

    record ItemStock(String itemName, Integer hqStock, Integer safetyStock) {
    }

    /** @param monthlyOrderWon 발주가 없던 달은 나오지 않는다. 마지막은 이번 달이라 아직 끝나지 않았다 */
    record Operations(List<Month> monthlyOrderWon, List<StoreOrders> topStoresLast30Days, long ordersWaitingApproval, long ordersApprovedAllTime,
                      long ordersRejectedAllTime, long itemsActive, long itemsLowStock, long itemsOutOfStock, List<ItemStock> lowStockItems) {
    }

    Operations read(int months) {
        LocalDateTime from = YearMonth.now().minusMonths(months - 1L).atDay(1).atStartOfDay();
        List<Month> monthly = orderRequestRepository.findMonthlyOrderAmountTrend(from, OrderStatus.SENT_TO_HQ).stream()
                .map(r -> new Month("%d-%02d".formatted(((Number) r[0]).intValue(), ((Number) r[1]).intValue()), ((Number) r[2]).longValue())).toList();
        List<StoreOrders> top = orderRequestRepository.findTopStoreOrderFrequency(LocalDateTime.now().minusDays(30), OrderStatus.SENT_TO_HQ,
                        PageRequest.of(0, TOP_STORES)).stream()
                .map(r -> new StoreOrders((String) r[0], ((Number) r[1]).longValue())).toList();
        List<ItemStock> low = itemRepository.findLowStockItems().stream()
                .sorted(Comparator.comparingInt(i -> i.getCurrentStock() - i.getMinStockLevel()))
                .map(i -> new ItemStock(i.getName(), i.getCurrentStock(), i.getMinStockLevel())).toList();
        return new Operations(monthly, top, orderRequestRepository.countStoreOrders(OrderStatus.ORDERED),
                orderRequestRepository.countStoreOrders(OrderStatus.APPROVED), orderRequestRepository.countStoreOrders(OrderStatus.REJECTED),
                itemRepository.countActiveItems(), itemRepository.countLowStockItems(), itemRepository.countOutOfStockItems(), low);
    }
}
