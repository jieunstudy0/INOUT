package com.jstudy.inout.order.service;

import java.time.LocalDate;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.dto.OrderCreateRequest;
import com.jstudy.inout.order.dto.OrderAdminDetailResponse;
import com.jstudy.inout.order.dto.OrderListResponse;
import com.jstudy.inout.order.dto.OrderPreResponse;
import com.jstudy.inout.order.entity.CartDetail;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.CartDetailRepository;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OrderEmpService {

    private final CartDetailRepository cartDetailRepository;
    private final UserRepository userRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final ItemRepository itemRepository;
    private final DeliveryRepository deliveryRepository;
    private final Notifier notifier;

    @Transactional(readOnly = true)
    public OrderPreResponse getOrderPreview(Long userId, OrderCreateRequest request) {

        List<CartDetail> selectedItems = cartDetailRepository.findWithCartAndUserByIds(request.getCartDetailIds());

        if (selectedItems.isEmpty()) {
            throw new InoutException(ErrorCode.EMPTY_SELECTION);
        }

        User user = userRepository.findById(userId).orElseThrow();

        for (CartDetail detail : selectedItems) {
            if (!detail.getCart().getUser().getId().equals(userId)) {
                throw new InoutException(ErrorCode.NOT_OWNER, "본인의 장바구니 상품만 발주할 수 있습니다.");
            }
        }
        return OrderPreResponse.from(user, selectedItems);
    }

    @Transactional
    public Long submitOrderRequest(Long userId, OrderCreateRequest request) {

        LocalDate dueDate = OrderRequest.checkDueDate(request.getDeliveryDueDate(), LocalDate.now());
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));

        List<CartDetail> selectedItems = cartDetailRepository.findWithCartAndUserByIds(request.getCartDetailIds());

        if (selectedItems.isEmpty()) {
            throw new InoutException(ErrorCode.EMPTY_ORDER);
        }

        for (CartDetail cartItem : selectedItems) {
            if (!cartItem.getCart().getUser().getId().equals(userId)) {
                throw new InoutException(ErrorCode.NOT_OWNER, "본인의 장바구니 상품만 발주할 수 있습니다.");
            }

            Item item = itemRepository.findByIdWithLock(cartItem.getItem().getItemId())
                    .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));

            if (item.getCurrentStock() < cartItem.getQuantity()) {
                throw new InoutException(ErrorCode.STOCK_SHORTAGE, item.getName() + " 재고가 부족합니다.");
            }
        }

        long calculatedTotalPrice = selectedItems.stream()
                .mapToLong(cd -> cd.getItem().getUnitPrice() * cd.getQuantity())
                .sum();

        OrderRequest orderRequest = OrderRequest.builder()
                .requestUser(user)
                .status(OrderStatus.REQUESTED)
                .totalPrice(calculatedTotalPrice)
                .requestDate(LocalDateTime.now())
                .receiverName(resolveReceiverName(request, user))
                .receiverPhone(resolveReceiverPhone(request, user))
                .destinationAddress(resolveDestinationAddress(request, user))
                .deliveryDueDate(dueDate)
                .build();

        orderRequestRepository.save(orderRequest);

        for (CartDetail cartItem : selectedItems) {
            OrderDetail detail = OrderDetail.builder()
                    .orderRequest(orderRequest)
                    .item(cartItem.getItem())
                    .requestQuantity(cartItem.getQuantity())
                    .itemPriceSnapshot(cartItem.getItem().getUnitPrice())
                    .status(OrderDetailStatus.WAITING)
                    .build();
            orderDetailRepository.save(detail);
        }

        cartDetailRepository.updateDeletedStatusInBatch(request.getCartDetailIds());

        if (user.getStore() != null) {
            notifier.send(NotificationType.ORDER_REQUESTED,
                    user.getName() + " 님의 발주 기안이 도착했습니다",
                    selectedItems.size() + "개 품목 · 확인 후 승인·결제해 주세요.", userId,
                    Target.storeOwners(user.getStore().getId(), "/owner/orders/" + orderRequest.getId()));
        }
        return orderRequest.getId();
    }

    /**
     * 직원의 발주 내역, 최근 순. 배송이 만들어진 발주에는 배송 상태가 함께 온다.
     * @param storeId 우리 매장 전체를 볼 때 그 매장 번호. null이면 내가 올린 발주만
     */
    @Transactional(readOnly = true)
    public Page<OrderListResponse> getOrders(Long userId, Long storeId, Pageable pageable) {
        Page<Long> ids = orderRequestRepository.findStaffOrderIds(storeId, storeId == null ? userId : null,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        if (ids.isEmpty()) {
            return ids.map(id -> null);
        }
        Map<Long, OrderRequest> orders = orderRequestRepository.findAllWithDetailsByIdIn(ids.getContent()).stream()
                .collect(Collectors.toMap(OrderRequest::getId, Function.identity()));
        Map<Long, DeliveryStatus> deliveries = deliveryRepository.findByOrderRequest_IdIn(ids.getContent()).stream()
                .collect(Collectors.toMap(d -> d.getOrderRequest().getId(), Delivery::getStatus));
        return ids.map(id -> toListItem(orders.get(id), userId, deliveries.get(id)));
    }

    private static OrderListResponse toListItem(OrderRequest order, Long userId, DeliveryStatus deliveryStatus) {
        String repName = order.getOrderDetails().isEmpty() ? "상품 없음"
                : order.getOrderDetails().get(0).getItem().getName();
        int extraCount = order.getOrderDetails().size() - 1;

        return OrderListResponse.builder()
                .orderRequestId(order.getId())
                .requestDate(order.getRequestDate())
                .status(order.getStatus())
                .totalPrice(order.getTotalPrice())
                .itemCount(order.getOrderDetails().size())
                .representativeItemName(extraCount > 0 ? repName + " 외 " + extraCount + "건" : repName)
                .deliveryDueDate(order.getDeliveryDueDate())
                .employeeName(UserDisplayNames.displayName(order.getRequestUser()))
                .mine(order.getRequestUser().getId().equals(userId))
                .deliveryStatus(deliveryStatus)
                .build();
    }

    /** 발주 상세 (조회만). 내가 올린 발주이거나 우리 매장의 발주일 때. storeId: 보는 사람의 매장, 없으면 null */
    @Transactional(readOnly = true)
    public OrderAdminDetailResponse getOrderDetails(Long userId, Long storeId, Long orderRequestId) {

        OrderRequest order = orderRequestRepository.findWithDetailsGraphById(orderRequestId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));

        User requester = order.getRequestUser();
        boolean sameStore = storeId != null && requester.getStore() != null && storeId.equals(requester.getStore().getId());
        if (!sameStore && !requester.getId().equals(userId)) {
            throw new InoutException(ErrorCode.NOT_OWNER, "우리 매장의 발주만 조회할 수 있습니다.");
        }

        return OrderAdminDetailResponse.forStore(order);
    }

    /**
     * 직원이 자기 발주 기안을 취소한다. 점주가 아직 승인·결제하지 않은 '기안 승인 대기'(REQUESTED)에서만 된다.
     * 점주가 결제한 뒤(본사 승인 대기)는 점주의 돈이 이미 빠졌으므로 직원이 취소·환불할 수 없다 → 점주에게 요청한다.
     * 점주의 승인·결제와 겹치지 않게 발주 행을 잠그고 상태를 확인한다.
     */
    @Transactional
    public void cancelOrder(Long userId, Long orderRequestId) {

        OrderRequest order = orderRequestRepository.findByIdForUpdate(orderRequestId)
                .orElseThrow(() -> new InoutException(ErrorCode.ORDER_NOT_FOUND));

        if (!order.getRequestUser().getId().equals(userId)) {
            throw new InoutException(ErrorCode.NOT_OWNER, "본인의 발주만 취소할 수 있습니다.");
        }

        if (order.getStatus() != OrderStatus.REQUESTED) {
            throw new InoutException(ErrorCode.INVALID_ORDER_STATUS,
                    "점주가 이미 승인했거나 처리가 끝난 발주는 취소할 수 없습니다. 점주에게 [발주 수정·취소] 요청을 남겨 주세요.");
        }
        order.updateStatus(OrderStatus.CANCELLED);
        order.updateProcessDate(LocalDateTime.now());

        // 기안을 받은 점주에게 취소됐다고 알린다
        User requester = order.getRequestUser();
        if (requester.getStore() != null) {
            notifier.send(NotificationType.ORDER_REJECTED,
                    requester.getName() + " 님이 발주 기안 #" + orderRequestId + "을 취소했습니다",
                    "점주 승인 전에 직원이 취소한 기안입니다. 처리할 필요가 없습니다.", userId,
                    Target.storeOwners(requester.getStore().getId(), "/owner/orders/" + orderRequestId));
        }
    }

    private String resolveReceiverName(OrderCreateRequest request, User user) {
        return StringUtils.hasText(request.getReceiverName()) ? request.getReceiverName().trim() : user.getName();
    }

    private String resolveReceiverPhone(OrderCreateRequest request, User user) {
        return StringUtils.hasText(request.getReceiverPhone()) ? request.getReceiverPhone().trim() : user.getPhone();
    }

    private String resolveDestinationAddress(OrderCreateRequest request, User user) {
        if (StringUtils.hasText(request.getDestinationAddress())) {
            return request.getDestinationAddress().trim();
        }
        if (user.getStore() != null && StringUtils.hasText(user.getStore().getAddress())) {
            return user.getStore().getAddress().trim();
        }
        return "(매장 주소 미등록)";
    }
}