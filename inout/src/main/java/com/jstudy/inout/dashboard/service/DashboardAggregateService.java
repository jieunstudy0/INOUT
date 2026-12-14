package com.jstudy.inout.dashboard.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.dashboard.dto.DashboardSummaryResponse;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class DashboardAggregateService {

    private final ItemRepository itemRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final OrderDetailRepository orderDetailRepository;

    @Cacheable(value = CacheConfig.DASHBOARD_SUMMARY, key = "'admin'")
    @Transactional(readOnly = true)
    public DashboardSummaryResponse getCachedAggregateSummary() {

        LocalDateTime startOfDay = LocalDate.now().atStartOfDay();

        long normalStockCount      = itemRepository.countNormalStockItems();
        long lowStockCount         = itemRepository.countLowStockItems();
        long outOfStockCount       = itemRepository.countOutOfStockItems();
        long totalActiveStockCount = itemRepository.countActiveItems();
        long todayNewOrderCount  = orderRequestRepository.countTodayOrders(startOfDay, OrderStatus.SENT_TO_HQ);
        long completedOrderCount = orderRequestRepository.countStoreOrders(OrderStatus.APPROVED);
        long rejectedOrderCount  = orderRequestRepository.countStoreOrders(OrderStatus.REJECTED);
        long totalOrderCount     = orderRequestRepository.countStoreOrders(null);
        Long rawOrderAmount = orderRequestRepository.sumTodayOrderAmount(
                startOfDay, OrderStatus.SENT_TO_HQ);
        long todayOrderAmount = rawOrderAmount != null ? rawOrderAmount : 0L;

        long aiSuggestedPendingOrderCount = orderDetailRepository.countWaitingHqPurchaseDraftItems();

        return DashboardSummaryResponse.builder()
                .todayNewOrderCount(todayNewOrderCount)
                .lowStockCount(lowStockCount)
                .todayOrderAmount(todayOrderAmount)
                .normalStockCount(normalStockCount)
                .outOfStockCount(outOfStockCount)
                .totalActiveStockCount(totalActiveStockCount)
                .completedOrderCount(completedOrderCount)
                .rejectedOrderCount(rejectedOrderCount)
                .totalOrderCount(totalOrderCount)
                .aiSuggestedPendingOrderCount(aiSuggestedPendingOrderCount)
                .build();
    }

    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, key = "'admin'")
    public void evictCachedAggregateSummary() {
    }
}
