package com.jstudy.inout.dashboard.service;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.dashboard.dto.DashboardSummaryResponse;
import com.jstudy.inout.inquiry.repository.InquiryRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardService {

    private final OrderRequestRepository orderRequestRepository;
    private final InquiryRepository inquiryRepository;
    private final DashboardAggregateService dashboardAggregateService;

    @Transactional(readOnly = true)
    public DashboardSummaryResponse getDashboardSummary(User user) {
        DashboardSummaryResponse aggregate = dashboardAggregateService.getCachedAggregateSummary();

        String storeName = (user.getStore() != null) ? user.getStore().getName() : "지점 미지정";

        return DashboardSummaryResponse.builder()
                .userName(user.getName())
                .storeName(storeName)
                .todayNewOrderCount(aggregate.getTodayNewOrderCount())
                .lowStockCount(aggregate.getLowStockCount())
                .todayOrderAmount(aggregate.getTodayOrderAmount())
                .normalStockCount(aggregate.getNormalStockCount())
                .outOfStockCount(aggregate.getOutOfStockCount())
                .totalActiveStockCount(aggregate.getTotalActiveStockCount())
                .completedOrderCount(aggregate.getCompletedOrderCount())
                .rejectedOrderCount(aggregate.getRejectedOrderCount())
                .totalOrderCount(aggregate.getTotalOrderCount())
                .waitingInquiryCount(inquiryRepository.countWaitingForHq())
                .aiDraftInquiryCount(inquiryRepository.countWaitingForHqWithAiDraft())
                .undecidedOrderCount(orderRequestRepository.countUndecidedPartialOrders())
                .aiSuggestedPendingOrderCount(aggregate.getAiSuggestedPendingOrderCount())
                .build();
    }

    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public void evictDashboardSummary() {
        try {
            dashboardAggregateService.evictCachedAggregateSummary();
        } catch (RuntimeException ex) {
            // CacheErrorHandler / ResilientCacheManager가 대부분의 경우를 삼키지만,
            // 프록시·직접 호출 경로에서의 예외가 호출부(AI 저장 등)로 전파되지 않게 이중 방어한다.
            log.warn("[Dashboard] 집계 캐시 무효화 실패(무시). cause={}", ex.getMessage());
        }
    }
}
