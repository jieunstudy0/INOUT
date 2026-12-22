package com.jstudy.inout.order.service;

import com.jstudy.inout.payment.entity.DepositSource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import com.jstudy.inout.common.config.CacheConfig;
import org.springframework.transaction.annotation.Transactional;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.util.SearchKeyword;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.order.dto.*;
import com.jstudy.inout.order.dto.OrderProcessRequest.ItemStatusUpdate;
import com.jstudy.inout.order.entity.*;
import com.jstudy.inout.order.event.OrderStateChangedEvent;
import com.jstudy.inout.order.repository.*;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.service.DepositService;
import com.jstudy.inout.stock.entity.*;
import com.jstudy.inout.stock.exception.NotEnoughStockException;
import com.jstudy.inout.stock.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import java.util.Comparator;
import java.util.HashSet;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderAdmService {

    private final OrderRequestRepository orderRequestRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final StockUsageHistoryRepository usageHistoryRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final OrderApprovalTxService orderApprovalTxService;
    private final DeliveryService deliveryService;
    private final DepositService depositService; 
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;

    @Transactional(readOnly = true)
    public List<OrderAdminResponse> getAllOrders(OrderStatus status) {
        return getAllOrders(status, null);
    }

    /**
     * 본사 발주 목록. type으로 매장 발주([발주 관리])와 본사 구매 발주([상품·재고 › 입고])를 나눠 본다. null이면 둘 다.
     */
    @Transactional(readOnly = true)
    public List<OrderAdminResponse> getAllOrders(OrderStatus status, OrderType type) {
        List<OrderRequest> orders = findForAdmin(status);
        if (type != null) {
            orders = orders.stream().filter(o -> o.getOrderType() == type).toList();
        }
        return toAdminResponses(orders);
    }

    /** 본사 [발주 관리] 목록 한 쪽. 매장 발주만, 최근에 주문한 순. statuses가 비면 직원 기안(REQUESTED)을 뺀 전부. keyword는 주문번호·요청자·매장·품목 이름 */
    @Transactional(readOnly = true)
    public Page<OrderAdminResponse> getStoreOrderPage(List<OrderStatus> statuses, String keyword, int page, int size) {
        Set<OrderStatus> wanted = statuses == null || statuses.isEmpty()
                ? EnumSet.allOf(OrderStatus.class) : EnumSet.copyOf(statuses);
        wanted.remove(OrderStatus.REQUESTED);   // 점주가 결제하기 전의 기안은 본사에 보이지 않는다
        Pageable pageable = PageRequest.of(page, size);
        if (wanted.isEmpty()) {
            return Page.empty(pageable);
        }
        SearchKeyword search = SearchKeyword.of(keyword);
        Page<Long> ids = orderRequestRepository.findStoreOrderIds(wanted, search.id(), search.pattern(), pageable);
        if (ids.isEmpty()) {
            return new PageImpl<>(List.of(), pageable, ids.getTotalElements());
        }
        // IN 조회는 순서를 지키지 않으므로 번호 순서대로 다시 맞춘다
        Map<Long, OrderRequest> byId = orderRequestRepository.findAllWithDetailsByIdIn(ids.getContent()).stream()
                .collect(Collectors.toMap(OrderRequest::getId, Function.identity()));
        List<OrderRequest> orders = ids.getContent().stream().map(byId::get).filter(Objects::nonNull).toList();
        return new PageImpl<>(toAdminResponses(orders), pageable, ids.getTotalElements());
    }

    private List<OrderRequest> findForAdmin(OrderStatus status) {
        List<OrderRequest> orders;
        if (status == null) {
            // 본사: 일반 직원 기안(REQUESTED) 제외 — 점주 결제 완료(ORDERED) 이상만
            orders = orderRequestRepository.findAllHqVisibleWithDetailsOrderByDateDesc(OrderStatus.REQUESTED);
        } else if (status == OrderStatus.REQUESTED) {
            orders = List.of();   // 직원 기안은 점주가 결제하기 전이라 본사 목록에 없다 (AI 입고 초안은 [입고]에서 본다)
        } else {
            orders = orderRequestRepository.findAllWithDetailsByStatusOrderByDateDesc(status);
        }
        return orders;
    }

    private List<OrderAdminResponse> toAdminResponses(List<OrderRequest> orders) {
        return orders.stream().map(order -> {
            String repItemName = "상품 없음";
            int itemCount = 0;

            if (order.getOrderDetails() != null && !order.getOrderDetails().isEmpty()) {
                repItemName = order.getOrderDetails().get(0).getItem().getName();
                itemCount = order.getOrderDetails().size();
            }
            return OrderAdminResponse.builder()
                    .orderRequestId(order.getId())
                    .storeName(UserDisplayNames.storeName(order.getRequestUser()))
                    .employeeName(UserDisplayNames.displayName(order.getRequestUser()))
                    .requestDate(order.getRequestDate())
                    .status(order.getStatus())
                    .totalPrice(order.getTotalPrice())
                    .representativeItemName(repItemName)
                    .itemCount(itemCount)
                    .quantityKey(order.quantityKey())
                    .orderType(order.getOrderType())
                    .deliveryDueDate(order.getDeliveryDueDate())
                    .build();
        }).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public OrderAdminDetailResponse getOrderDetail(Long orderId) {
        OrderRequest order = orderRequestRepository.findByIdWithDetails(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));
        boolean aiSuggestedOrder = order.isHqPurchase();

        List<OrderAdminDetailResponse.ItemDto> items =
                (order.getOrderDetails() == null ? List.<OrderDetail>of() : order.getOrderDetails())
                .stream().map(d -> OrderAdminDetailResponse.ItemDto.builder()
                        .orderDetailId(d.getOrderDetailId())
                        .itemId(d.getItem().getItemId())
                        .itemName(d.getItem().getName())
                        .imageUrl(d.getItem().getImageUrl())
                        .quantity(d.getRequestQuantity())
                        // 입고 요청은 매장에 파는 값이 아니라 들여오는 값이다. 원가를 모르면 비워 둔다
                        .priceSnapshot(aiSuggestedOrder ? d.getUnitCost() : d.getItemPriceSnapshot())
                        .subTotal(lineAmount(aiSuggestedOrder ? d.getUnitCost() : d.getItemPriceSnapshot(), d, aiSuggestedOrder))
                        .status(d.getStatus())
                        .processReason(d.getProcessReason())
                        .isAiSuggested(d.isAiSuggested())
                        .aiReason(d.getAiReason())
                        .receivedQuantity(d.getReceivedQuantity())
                        .hqStock(d.getItem().getCurrentStock())
                        .lineNote(d.getLineNote())
                        .lotNo(d.getLotNo())
                        .expiryDate(d.getExpiryDate())
                        .build())
                .collect(Collectors.toList());

        return OrderAdminDetailResponse.builder()
                .orderRequestId(order.getId())
                .requestDate(order.getRequestDate())
                .status(order.getStatus())
                .storeName(UserDisplayNames.storeName(order.getRequestUser()))
                .employeeName(UserDisplayNames.displayName(order.getRequestUser()))
                .totalPrice(aiSuggestedOrder ? order.purchaseCost() : order.getTotalPrice())
                .unknownCostCount(aiSuggestedOrder ? order.unknownCostLines() : 0)
                .quantityKey(order.quantityKey())
                .rejectReason(order.getRejectReason())
                .deliveryDueDate(order.getDeliveryDueDate())
                .aiSuggestedOrder(aiSuggestedOrder)
                .vendorName(aiSuggestedOrder ? order.vendorName() : null)
                .expectedInboundAt(aiSuggestedOrder
                        ? order.expectedInboundAt()
                        : null)
                .inboundStatusLabel(aiSuggestedOrder ? hqInboundLabel(order) : null)
                .production(order.isProduction())
                .productionStage(order.getProductionStage())
                .productionStartedAt(order.getProductionStartedAt())
                .productionShippedAt(order.getProductionShippedAt())
                .inboundPurposeLabel(order.getInboundPurpose() == null ? null : order.getInboundPurpose().getLabel())
                .desiredInboundDate(order.getDesiredInboundDate())
                .allowPartialInbound(aiSuggestedOrder ? order.allowsPartialInbound() : null)
                .items(items)
                .build();
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public void processOrderItems(Long orderId, OrderProcessRequest request, Long adminId) {
        OrderRequest order = orderRequestRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));
        User adminUser = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));
        boolean hqPurchase = order.isHqPurchase();

        if (order.getStatus() == OrderStatus.REQUESTED) {
            if (!hqPurchase) {
                throw new InoutException(ErrorCode.NOT_PAID_ORDER);
            }
            // AI 자동발주 초안은 HQ 구매발주이므로 결제 없이 승인 처리 가능
            order.prepareHqPurchaseSnapshot();
        } else if (!order.getStatus().isAwaitingHq() && order.getStatus() != OrderStatus.PARTIAL) {
            // 취소·반려되어 이미 환불된 발주의 품목을 다시 승인하거나 환불하지 않는다
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS, "처리가 끝났거나 취소된 발주입니다. 품목을 바꿀 수 없습니다.");
        }
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new InoutException(ErrorCode.EMPTY_ORDER_ITEMS, "처리할 발주 상세 항목이 없습니다.");
        }
        order.requireSameQuantities(request.quantityKey());

        // 모두 검사한 뒤에만 바꾼다 (고른 품목 중 하나라도 처리할 수 없으면 아무것도 바꾸지 않는다)
        List<ItemDecision> decisions = checkDecisions(orderId, request.items(), hqPurchase);
        if (!hqPurchase) {
            applyStoreDecisions(order, decisions, adminUser);
        }
        decisions.forEach(d -> d.detail().decide(d.target(), d.reason()));

        // 매장 발주에서 대기로만 두었으면 아직 아무것도 정하지 않은 것이다 → 본사 승인 대기 그대로
        boolean undecided = order.getOrderDetails().stream().noneMatch(d -> d.getStatus().isProcessed());
        if (!hqPurchase && undecided) {
            return;
        }
        updateOrderStatus(order);
        publishOrderStateChanged(order);
    }

    private record ItemDecision(OrderDetail detail, OrderDetailStatus target, String reason) {
    }

    private List<ItemDecision> checkDecisions(Long orderId, List<ItemStatusUpdate> updates, boolean hqPurchase) {
        Set<Long> seen = new HashSet<>();
        List<ItemDecision> decisions = new ArrayList<>();
        for (ItemStatusUpdate update : updates) {
            if (!seen.add(update.orderDetailId())) {
                throw new InoutException(ErrorCode.EMPTY_ORDER_ITEMS, "같은 품목이 두 번 들어 있습니다.");
            }
            OrderDetail detail = orderDetailRepository
                    .findByOrderDetailIdAndOrderRequest_Id(update.orderDetailId(), orderId)
                    .orElseThrow(() -> new InoutException(ErrorCode.ORDER_DETAIL_NOT_FOUND));
            OrderDetailStatus current = detail.getStatus();
            OrderDetailStatus target = update.status();
            if (target == null) {
                throw new InoutException(ErrorCode.EMPTY_ORDER_ITEMS, "승인·반려·대기 중 하나를 골라 주세요.");
            }
            // 대기로 둔 품목에 [대기]를 다시 누르면 사유를 고치는 것이다. 그 밖에 같은 상태면 할 일이 없다
            if (current == target && target != OrderDetailStatus.DELAYED) continue;
            if (current.isProcessed()) {
                throw new InoutException(ErrorCode.ALREADY_PROCESSED_DETAIL);
            }
            if (target == OrderDetailStatus.WAITING) {
                throw new InoutException(ErrorCode.WAITING_ROLLBACK_FORBIDDEN);
            }
            String reason = null;
            if (!hqPurchase && target == OrderDetailStatus.REJECTED) {
                reason = ProcessReason.require(update.reason(), ErrorCode.REJECT_REASON_REQUIRED, "반려 사유");
            } else if (!hqPurchase && target == OrderDetailStatus.DELAYED) {
                reason = ProcessReason.require(update.reason(), ErrorCode.HOLD_REASON_REQUIRED, "대기 사유");
            }
            decisions.add(new ItemDecision(detail, target, reason));
        }
        return decisions;
    }

    /** 매장 발주: 승인은 본사 재고에서 빼고, 반려는 그 품목 금액을 환불한다. 락은 상품 번호 순서로 잡는다 (서로 기다리며 멈추지 않게) */
    private void applyStoreDecisions(OrderRequest order, List<ItemDecision> decisions, User adminUser) {
        decisions.stream().filter(d -> d.target() == OrderDetailStatus.APPROVED)
                .map(ItemDecision::detail)
                .sorted(Comparator.comparing(detail -> detail.getItem().getItemId()))
                .forEach(detail -> approveItemStock(detail, adminUser, order.getId()));
        decisions.stream().filter(d -> d.target() == OrderDetailStatus.REJECTED)
                .forEach(d -> issuePartialRefund(order, d.detail(), adminUser.getId()));
    }

    public BulkOrderResponse bulkApproveOrders(BulkOrderRequest request, Long adminId) {
        int successCount = 0;
        int autoRejectCount = 0;
        List<BulkOrderResponse.FailedOrder> failures = new ArrayList<>();

        if (request.orders() == null || request.orders().isEmpty()) {
            throw new InoutException(ErrorCode.EMPTY_SELECTION, "승인할 발주를 골라 주세요.");
        }
        for (BulkOrderRequest.Pick pick : request.orders()) {
            Long orderId = pick.orderId();
            try {
                boolean approved = orderApprovalTxService.processSingleOrderApproval(orderId, adminId, pick.quantityKey());
                if (approved) successCount++;
                else autoRejectCount++;
            } catch (NotEnoughStockException e) {
                orderApprovalTxService.processSingleOrderRejection(orderId, adminId, "자동 반려: " + e.getMessage(), pick.quantityKey());
                failures.add(BulkOrderResponse.FailedOrder.builder().orderId(orderId).reason("재고 부족").build());
            } catch (InoutException e) {
                // 승인 대기가 아닌 발주 등 — 이 건만 건너뛰고 나머지는 계속 처리한다
                failures.add(BulkOrderResponse.FailedOrder.builder().orderId(orderId).reason(e.getMessage()).build());
            } catch (Exception e) {
                // 원인은 로그에만 남기고, 화면에는 정해 둔 문구만 보낸다 (예외 문구에는 SQL·내부 정보가 들어갈 수 있다)
                log.error("일괄 승인 중 오류 - orderId={}", orderId, e);
                failures.add(BulkOrderResponse.FailedOrder.builder().orderId(orderId)
                        .reason(ErrorCode.INTERNAL_ERROR.getMessage()).build());
            }
        }

        return BulkOrderResponse.builder()
                .successCount(successCount).autoRejectCount(autoRejectCount)
                .failureCount(failures.size()).failures(failures).build();
    }

    /**
     * 본사 최종 승인 — ORDERED → APPROVED (재고 차감·배송 생성)
     */
    @Transactional
    public void approveOrder(Long orderId, Long adminId, OrderApproveRequest request) {
        OrderRequest order = orderRequestRepository.findById(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));
        boolean aiDraftBypass = order.isHqPurchase() && order.getStatus() == OrderStatus.REQUESTED;
        if (!(order.getStatus().isAwaitingHq() || aiDraftBypass)) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS, "본사 승인 대기 상태의 발주만 승인할 수 있습니다.");
        }
        boolean ok = orderApprovalTxService.processSingleOrderApproval(orderId, adminId, request == null ? null : request.quantityKey());
        if (!ok) {
            throw new InoutException(ErrorCode.STOCK_SHORTAGE, "재고 부족으로 승인이 거부되었습니다. 발주가 자동 반려·환불 처리되었습니다.");
        }
    }

    /**
     * 본사 반려 — ORDERED → REJECTED + 예치금 전액 환불. 사유는 필수이고 점주·직원에게 보인다
     */
    public void rejectOrder(Long orderId, Long adminId, OrderRejectRequest request) {
        OrderRequest peek = orderRequestRepository.findById(orderId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));
        if (!peek.getStatus().isAwaitingHq()) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS, "본사 승인 대기 상태의 발주만 반려할 수 있습니다.");
        }
        String reason = ProcessReason.require(request == null ? null : request.getReason(), ErrorCode.REJECT_REASON_REQUIRED, "반려 사유");
        orderApprovalTxService.processSingleOrderRejection(orderId, adminId, reason, request.getQuantityKey());
    }

    private void approveItemStock(OrderDetail detail, User adminUser, Long orderId) {
        Item item = itemRepository.findByIdWithLock(detail.getItem().getItemId())
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));
        entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);
        if (item.getCurrentStock() < detail.getRequestQuantity()) {
            throw new InoutException(ErrorCode.STOCK_SHORTAGE, "본사 재고가 모자라 아무 품목도 처리하지 않았습니다. "
                    + item.getName() + " (재고 " + item.getCurrentStock() + "개, 발주 " + detail.getRequestQuantity() + "개)");
        }
        item.removeStock(detail.getRequestQuantity());
        detail.recordShipment(item.stockUnitCost(), LocalDateTime.now());

        StockUsageHistory usage = StockUsageHistory.builder()
                .item(item).user(adminUser).usageQuantity(detail.getRequestQuantity())
                .resultStock(item.getCurrentStock()).memo("발주 승인 차감 (#" + orderId + ")").build();
        usageHistoryRepository.save(usage);
    }

    private void issuePartialRefund(OrderRequest order, OrderDetail detail, Long adminId) {
        long refundAmount = detail.getItemPriceSnapshot() * detail.getRequestQuantity();
        depositService.refundDeposit(
                order.getRequestUser().getId(), adminId, 
                DepositDto.RefundRequest.builder()
                        .amount(refundAmount)
                        .description("품목 반려 부분 환불 (#" + order.getId() + " - " + detail.getItem().getName() + ")")
                        .build(),
                DepositSource.orderItem(order.getId(), detail.getOrderDetailId())
        );
    }

    private void updateOrderStatus(OrderRequest order) {
        boolean allApproved = true;
        boolean allRejected = true;
        boolean hasWaitingOrDelayed = false;

        for (OrderDetail detail : order.getOrderDetails()) {
            if (detail.getStatus() == OrderDetailStatus.WAITING || detail.getStatus() == OrderDetailStatus.DELAYED) {
                hasWaitingOrDelayed = true;
                allApproved = false;
                allRejected = false;
            } else if (detail.getStatus() == OrderDetailStatus.APPROVED) {
                allRejected = false;
            } else if (detail.getStatus() == OrderDetailStatus.REJECTED) {
                allApproved = false;
            }
        }

        boolean hqPurchase = order.isHqPurchase();
        if (allApproved) {
            order.updateStatus(OrderStatus.APPROVED);
        } else if (allRejected) {
            order.updateStatus(OrderStatus.REJECTED);
            if (!order.isHqPurchase()) {
                order.updateRejectReason(joinReasons(order));
            }
        } else {
            order.updateStatus(OrderStatus.PARTIAL);
        }
        if (!hasWaitingOrDelayed && !allRejected) {
            if (hqPurchase) {
                // 본사 구매 발주: 고른 품목만 협력사에 주문한다 → 금액도 승인한 품목 합계로
                order.updateTotalPrice(approvedTotal(order));
                deliveryService.startHqInbound(order);
            } else {
                deliveryService.createDeliveryIfAbsentForCompletedOrder(order);
            }
        }
        order.updateProcessDate(LocalDateTime.now());
    }

    /** 품목별로 모두 반려한 발주의 반려 사유 = 품목 사유를 겹치지 않게 이은 것 (목록·엑셀·메일에서 쓴다) */
    private static String joinReasons(OrderRequest order) {
        String joined = order.getOrderDetails().stream().map(OrderDetail::getProcessReason)
                .filter(Objects::nonNull).distinct().collect(Collectors.joining(" / "));
        return joined.length() > 255 ? joined.substring(0, 254) + "…" : joined;
    }

    private static Long lineAmount(Long unit, OrderDetail d, boolean hqPurchase) {
        if (unit == null) {
            return hqPurchase ? null : 0L;
        }
        return unit * d.getRequestQuantity();
    }

    private static long approvedTotal(OrderRequest order) {
        return order.getOrderDetails().stream()
                .filter(d -> d.getStatus() == OrderDetailStatus.APPROVED)
                .mapToLong(d -> (d.getItemPriceSnapshot() == null ? 0L : d.getItemPriceSnapshot()) * (d.getRequestQuantity() == null ? 0 : d.getRequestQuantity()))
                .sum();
    }

    /** 본사 구매 발주가 지금 어느 단계인지 */
    /** 일부만 받고 남은 수량을 기다리는 중이면 "일부 입고 · 남은 n개 기다리는 중" */
    private static String partialInboundLabel(OrderRequest order, String otherwise) {
        List<OrderDetail> approved = order.getOrderDetails().stream()
                .filter(d -> d.getStatus() == OrderDetailStatus.APPROVED).toList();
        boolean someReceived = approved.stream().anyMatch(d -> d.inboundReceived() > 0);
        int remaining = approved.stream().mapToInt(OrderDetail::inboundRemaining).sum();
        return someReceived && remaining > 0 ? "일부 입고 · 남은 " + remaining + "개 기다리는 중" : otherwise;
    }

    private static String inboundWaitingLabel(OrderRequest order) {
        if (!order.isProduction()) {
            return order.isAwaitingSupplier() ? "협력사 수락 대기" : "협력사 배송 중 · 입고 대기";
        }
        return order.getProductionStage() == com.jstudy.inout.order.entity.ProductionStage.SHIPPED
                ? "공장 출고 · 입고 대기" : order.getProductionStage().getLabel();
    }

    static String hqInboundLabel(OrderRequest order) {
        boolean waiting = order.getOrderDetails().stream().anyMatch(d -> d.getStatus().isWaiting());
        return switch (order.getStatus()) {
            case COMPLETED -> {
                long short_ = order.getOrderDetails().stream()
                        .filter(d -> d.getStatus() == OrderDetailStatus.APPROVED && d.getReceivedQuantity() != null
                                && d.getReceivedQuantity() < d.getRequestQuantity())
                        .count();
                yield short_ > 0 ? "본사 창고 입고 완료 · 덜 받은 품목 " + short_ + "개" : "본사 창고 입고 완료";
            }
            case REJECTED -> "전체 반려";
            case CANCELLED -> order.isProduction() ? "생산 불가" : "협력사 거절";
            case APPROVED -> partialInboundLabel(order, inboundWaitingLabel(order));
            case PARTIAL -> waiting ? "품목 검토 중" : partialInboundLabel(order, inboundWaitingLabel(order));
            default -> "AI 초안 · 승인 전";
        };
    }

    private void publishOrderStateChanged(OrderRequest order) {
        // 본사가 발주 상태를 바꾸는 길은 모두 여기를 지난다 (승인·반려·재고 부족 자동 반려·품목별 처리)
        log.info("[발주] 본사 처리: orderId={}, 상태={}, {}원", order.getId(), order.getStatus(), order.getTotalPrice());
        eventPublisher.publishEvent(new OrderStateChangedEvent(order.getId()));
    }





    @Transactional(readOnly = true)
    public void exportOrdersToExcel(HttpServletResponse response) throws IOException {
        // [발주 관리]에서 내려받는 파일이라 매장 발주만 넣는다 (본사 입고 요청은 [입고]에서 본다)
        List<OrderRequest> orders = orderRequestRepository.findAllWithDetailsOrderByDateDesc().stream()
                .filter(o -> !o.isHqPurchase()).toList();

        Workbook workbook = new XSSFWorkbook();
        Sheet sheet = workbook.createSheet("발주 내역");

        Row headerRow = sheet.createRow(0);
        String[] headers = {"주문번호", "매장명", "신청자", "신청일시", "상태", "총 금액", "반려 사유", "배송 요청 기한"};

        CellStyle headerStyle = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        headerStyle.setFont(font);
        headerStyle.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        headerStyle.setAlignment(HorizontalAlignment.CENTER);

        for (int i = 0; i < headers.length; i++) {
            Cell cell = headerRow.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(headerStyle);
        }

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

        int rowNum = 1;
        for (OrderRequest order : orders) {
            Row row = sheet.createRow(rowNum++);
            row.createCell(0).setCellValue(order.getId());
            row.createCell(1).setCellValue(UserDisplayNames.storeName(order.getRequestUser()));
            row.createCell(2).setCellValue(UserDisplayNames.displayName(order.getRequestUser()));
            row.createCell(3).setCellValue(order.getRequestDate().format(formatter));
            row.createCell(4).setCellValue(order.getStatus().toString());
            row.createCell(5).setCellValue(order.getTotalPrice());
            row.createCell(6).setCellValue(
                    order.getRejectReason() != null ? order.getRejectReason() : "");
            row.createCell(7).setCellValue(order.getDeliveryDueDate() != null ? order.getDeliveryDueDate().toString() : "");
        }

        for (int i = 0; i < headers.length; i++) {
            sheet.autoSizeColumn(i);
        }

        String fileName = URLEncoder.encode(
                "발주내역리스트_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")), "UTF-8");
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + ".xlsx\"");

        workbook.write(response.getOutputStream());
        workbook.close();
    }
}