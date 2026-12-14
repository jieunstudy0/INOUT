package com.jstudy.inout.dashboard.service;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.dashboard.dto.DashboardBoardResponse;
import com.jstudy.inout.dashboard.dto.DashboardBoardResponse.DueOrder;
import com.jstudy.inout.dashboard.dto.DashboardBoardResponse.Stage;
import com.jstudy.inout.dashboard.dto.DashboardBoardResponse.Waiting;
import com.jstudy.inout.dashboard.dto.DashboardStatisticsResponse;
import com.jstudy.inout.dashboard.dto.DashboardStatisticsResponse.ItemConsumption;
import com.jstudy.inout.dashboard.dto.DashboardStatisticsResponse.MonthlyTrend;
import com.jstudy.inout.dashboard.dto.DashboardStatisticsResponse.StoreFrequency;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 본사 대시보드의 먼저 볼 것과 그래프. 할 일 건수는 {@link DashboardService}와 각 목록에서 온다 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardAdminService {

    /** 기한이 이 날수 안으로 남으면 '가깝다'고 본다 */
    private static final int DUE_SOON_DAYS = 2;
    private static final Pageable FIRST = PageRequest.of(0, 1);
    private static final Pageable TOP_FIVE = PageRequest.of(0, 5);
    private static final int MONTHS = 6;

    private final OrderRequestRepository orderRequestRepository;
    private final DeliveryRepository deliveryRepository;
    private final ChangeRequestRepository changeRequestRepository;
    private final StockUsageHistoryRepository usageRepository;

    public DashboardBoardResponse getBoard() {
        List<ChangeRequestStatus> open = Arrays.stream(ChangeRequestStatus.values()).filter(s -> !s.isFinished()).toList();
        Page<OrderRequest> due = orderRequestRepository.findDueOrders(
                LocalDate.now().plusDays(DUE_SOON_DAYS), OrderStatus.SENT_TO_HQ, TOP_FIVE);
        Map<Long, DeliveryStatus> deliveries = deliveryRepository.findByOrderRequest_IdIn(due.map(OrderRequest::getId).getContent())
                .stream().collect(Collectors.toMap(d -> d.getOrderRequest().getId(), Delivery::getStatus));

        return new DashboardBoardResponse(
                first(orderRequestRepository.findOldestStoreOrders(OrderStatus.ORDERED, FIRST),
                        o -> new Waiting(o.getId(), storeName(o), o.getRequestDate())),
                first(deliveryRepository.findOldestStoreDeliveries(DeliveryStatus.READY, FIRST),
                        d -> new Waiting(d.getOrderRequest().getId(), storeName(d.getOrderRequest()), d.getCreatedAt())),
                first(changeRequestRepository.findOldestForHq(ChangeRequestCategory.DELIVERY_ISSUE, open, FIRST),
                        r -> new Waiting(r.getRefId(), r.getStore().getName(), r.getCreatedAt())),
                due.map(o -> new DueOrder(o.getId(), storeName(o), o.getDeliveryDueDate(), stageOf(o, deliveries.get(o.getId()))))
                        .getContent(),
                due.getTotalElements());
    }

    public DashboardStatisticsResponse getStatistics() {
        YearMonth thisMonth = YearMonth.now();
        YearMonth firstMonth = thisMonth.minusMonths(MONTHS - 1);
        LocalDateTime oneMonthAgo = LocalDateTime.now().minusMonths(1);

        // 발주가 없던 달은 조회 결과에 나오지 않으므로, 여섯 달을 먼저 놓고 채운다
        Map<YearMonth, Long> amounts = orderRequestRepository
                .findMonthlyOrderAmountTrend(firstMonth.atDay(1).atStartOfDay(), OrderStatus.SENT_TO_HQ).stream()
                .collect(Collectors.toMap(row -> YearMonth.of(intOf(row[0]), intOf(row[1])), row -> longOf(row[2])));

        return new DashboardStatisticsResponse(
                IntStream.range(0, MONTHS).mapToObj(firstMonth::plusMonths)
                        .map(m -> new MonthlyTrend(m.toString(), amounts.getOrDefault(m, 0L))).toList(),
                orderRequestRepository.findTopStoreOrderFrequency(oneMonthAgo, OrderStatus.SENT_TO_HQ, TOP_FIVE).stream()
                        .map(row -> new StoreFrequency((String) row[0], longOf(row[1]))).toList(),
                usageRepository.findTopConsumedItems(oneMonthAgo, TOP_FIVE).stream()
                        .map(row -> new ItemConsumption((String) row[0], (String) row[1], longOf(row[2]))).toList());
    }

    private static Stage stageOf(OrderRequest order, DeliveryStatus delivery) {
        if (delivery == DeliveryStatus.SHIPPING) return Stage.SHIPPING;
        return order.getStatus().isHqApproved() || delivery != null ? Stage.READY : Stage.APPROVAL;
    }

    private static String storeName(OrderRequest order) {
        Store store = order.getRequestUser().getStore();
        return store != null ? store.getName() : "매장 없음";
    }

    private static <T> Waiting first(List<T> rows, Function<T, Waiting> toWaiting) {
        return rows.stream().findFirst().map(toWaiting).orElse(null);
    }

    private static int intOf(Object number) {
        return ((Number) number).intValue();
    }

    private static long longOf(Object number) {
        return ((Number) number).longValue();
    }
}
