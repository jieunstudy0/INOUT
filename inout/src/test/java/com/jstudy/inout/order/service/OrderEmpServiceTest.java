package com.jstudy.inout.order.service;

import com.jstudy.inout.notification.service.Notifier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.dto.OrderCreateRequest;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.dto.OrderListResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import com.jstudy.inout.order.entity.Cart;
import com.jstudy.inout.order.entity.CartDetail;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.CartDetailRepository;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrderEmpServiceTest {

    @Mock
    private Notifier notifier;

    @Mock private com.jstudy.inout.payment.service.DepositService depositService;
    @InjectMocks
    private OrderEmpService orderEmpService;

    @Mock private CartDetailRepository cartDetailRepository;
    @Mock private UserRepository userRepository;
    @Mock private OrderRequestRepository orderRequestRepository;
    @Mock private OrderDetailRepository orderDetailRepository;
    @Mock private ItemRepository itemRepository;
    @Mock private DeliveryRepository deliveryRepository;
    @Mock private OrderOverlapService orderOverlapService;

    @Test
    @DisplayName("발주 요청 성공 - 장바구니 항목이 주문으로 변환되고 장바구니에서 삭제된다")
    void submitOrderRequest_Success() {
        Long userId = 1L;
        OrderCreateRequest request = OrderCreateRequest.builder()
                .cartDetailIds(List.of(10L, 11L))
                .build();

        Store store = Store.builder().name("본점").address("서울시 종로구").build();
        User user = User.builder().id(userId).name("김직원").phone("010-2222-3333").store(store).build();
        Cart cart = Cart.builder().cartId(1L).user(user).build();

        Item item1 = Item.builder().itemId(100L).unitPrice(2000L).currentStock(50).build();
        Item item2 = Item.builder().itemId(101L).unitPrice(3000L).currentStock(50).build();

        CartDetail cart1 = CartDetail.builder().cart(cart).item(item1).quantity(2).build();
        CartDetail cart2 = CartDetail.builder().cart(cart).item(item2).quantity(1).build();

        given(userRepository.findById(userId)).willReturn(Optional.of(user));
        given(cartDetailRepository.findWithCartAndUserByIds(request.getCartDetailIds())).willReturn(List.of(cart1, cart2));
        given(itemRepository.findByIdWithLock(100L)).willReturn(Optional.of(item1));
        given(itemRepository.findByIdWithLock(101L)).willReturn(Optional.of(item2));

        orderEmpService.submitOrderRequest(userId, request);

        ArgumentCaptor<OrderRequest> orderCaptor = ArgumentCaptor.forClass(OrderRequest.class);
        verify(orderRequestRepository, times(1)).save(orderCaptor.capture());
        verify(orderDetailRepository, times(2)).save(any(OrderDetail.class));
        verify(cartDetailRepository, times(1)).updateDeletedStatusInBatch(anyList());

        OrderRequest saved = orderCaptor.getValue();
        assertThat(saved.getReceiverName()).isEqualTo("김직원");
        assertThat(saved.getReceiverPhone()).isEqualTo("010-2222-3333");
        assertThat(saved.getDestinationAddress()).isEqualTo("서울시 종로구");
    }

    @Test
    @DisplayName("발주 요청 시 배송 필드가 있으면 OrderRequest 스냅샷에 그대로 저장된다")
    void submitOrderRequest_usesOverrideShippingWhenProvided() {
        Long userId = 1L;
        OrderCreateRequest request = OrderCreateRequest.builder()
                .cartDetailIds(List.of(10L))
                .receiverName("별도수령인")
                .receiverPhone("010-9999-8888")
                .destinationAddress("경기 성남시 분당구")
                .build();

        Store store = Store.builder().name("본점").address("서울시 종로구").build();
        User user = User.builder().id(userId).name("김직원").phone("010-2222-3333").store(store).build();
        Cart cart = Cart.builder().cartId(1L).user(user).build();
        Item item = Item.builder().itemId(100L).unitPrice(2000L).currentStock(50).build();
        CartDetail cartDetail = CartDetail.builder().cart(cart).item(item).quantity(1).build();

        given(userRepository.findById(userId)).willReturn(Optional.of(user));
        given(cartDetailRepository.findWithCartAndUserByIds(request.getCartDetailIds())).willReturn(List.of(cartDetail));
        given(itemRepository.findByIdWithLock(100L)).willReturn(Optional.of(item));

        orderEmpService.submitOrderRequest(userId, request);

        ArgumentCaptor<OrderRequest> orderCaptor = ArgumentCaptor.forClass(OrderRequest.class);
        verify(orderRequestRepository).save(orderCaptor.capture());
        OrderRequest saved = orderCaptor.getValue();
        assertThat(saved.getReceiverName()).isEqualTo("별도수령인");
        assertThat(saved.getReceiverPhone()).isEqualTo("010-9999-8888");
        assertThat(saved.getDestinationAddress()).isEqualTo("경기 성남시 분당구");
    }

    @Test
    @DisplayName("발주 요청 시 주소만 비어 있으면 소속 매장 주소를 기본값으로 저장한다")
    void submitOrderRequest_partialOverride_usesStoreAddressForBlankDestination() {
        Long userId = 1L;
        OrderCreateRequest request = OrderCreateRequest.builder()
                .cartDetailIds(List.of(10L))
                .receiverName("현장인수자")
                .receiverPhone("010-1111-2222")
                .build();

        Store store = Store.builder().name("창고").address("인천 연수구").build();
        User user = User.builder().id(userId).name("김직원").phone("010-2222-3333").store(store).build();
        Cart cart = Cart.builder().cartId(1L).user(user).build();
        Item item = Item.builder().itemId(100L).unitPrice(2000L).currentStock(50).build();
        CartDetail cartDetail = CartDetail.builder().cart(cart).item(item).quantity(1).build();

        given(userRepository.findById(userId)).willReturn(Optional.of(user));
        given(cartDetailRepository.findWithCartAndUserByIds(request.getCartDetailIds())).willReturn(List.of(cartDetail));
        given(itemRepository.findByIdWithLock(100L)).willReturn(Optional.of(item));

        orderEmpService.submitOrderRequest(userId, request);

        ArgumentCaptor<OrderRequest> orderCaptor = ArgumentCaptor.forClass(OrderRequest.class);
        verify(orderRequestRepository).save(orderCaptor.capture());
        OrderRequest saved = orderCaptor.getValue();
        assertThat(saved.getReceiverName()).isEqualTo("현장인수자");
        assertThat(saved.getReceiverPhone()).isEqualTo("010-1111-2222");
        assertThat(saved.getDestinationAddress()).isEqualTo("인천 연수구");
    }

    @Test
    @DisplayName("발주 내역: 매장 번호를 주면 매장 전체, 안 주면 내 것만 찾는다. 쪽에 담긴 순서를 지키고, 대표 품목·신청자·내 발주인지·배송 상태를 담는다")
    void getOrders_storeOrMine() {
        User me = User.builder().id(1L).name("한소희").build();
        User other = User.builder().id(2L).name("정유진").build();
        OrderRequest mine = OrderRequest.builder().id(100L).requestUser(me).status(OrderStatus.REQUESTED)
                .orderDetails(List.of(detail("키보드"), detail("마우스"), detail("모니터"))).build();
        OrderRequest others = OrderRequest.builder().id(101L).requestUser(other).status(OrderStatus.APPROVED)
                .orderDetails(List.of(detail("컵"))).build();
        PageRequest page = PageRequest.of(0, 10);
        given(orderRequestRepository.findStaffOrderIds(10L, null, page)).willReturn(new PageImpl<>(List.of(101L, 100L), page, 2));
        given(orderRequestRepository.findAllWithDetailsByIdIn(List.of(101L, 100L))).willReturn(List.of(mine, others));   // IN 조회는 순서를 지키지 않는다
        given(deliveryRepository.findByOrderRequest_IdIn(List.of(101L, 100L)))
                .willReturn(List.of(Delivery.builder().orderRequest(others).status(DeliveryStatus.SHIPPING).build()));

        List<OrderListResponse> store = orderEmpService.getOrders(1L, 10L, page).getContent();

        assertThat(store).extracting(OrderListResponse::getOrderRequestId).containsExactly(101L, 100L);
        assertThat(store).extracting(OrderListResponse::getRepresentativeItemName).containsExactly("컵", "키보드 외 2건");
        assertThat(store).extracting(OrderListResponse::getEmployeeName).containsExactly("정유진", "한소희");
        assertThat(store).extracting(OrderListResponse::isMine).containsExactly(false, true);
        assertThat(store).extracting(OrderListResponse::getDeliveryStatus).containsExactly(DeliveryStatus.SHIPPING, null);

        given(orderRequestRepository.findStaffOrderIds(null, 1L, page)).willReturn(Page.empty(page));
        assertThat(orderEmpService.getOrders(1L, null, page)).isEmpty();
    }

    @Test
    @DisplayName("발주 상세: 내 발주와 우리 매장 발주는 볼 수 있고, 다른 매장 발주는 막는다")
    void getOrderDetails_sameStore() {
        User other = User.builder().id(2L).name("정유진").store(Store.builder().id(10L).name("연남점").address("서울").build()).build();
        given(orderRequestRepository.findWithDetailsGraphById(101L)).willReturn(Optional.of(
                OrderRequest.builder().id(101L).requestUser(other).status(OrderStatus.APPROVED).orderDetails(List.of()).build()));

        assertThat(orderEmpService.getOrderDetails(1L, 10L, 101L).getOrderRequestId()).isEqualTo(101L);
        assertThat(orderEmpService.getOrderDetails(2L, null, 101L).getOrderRequestId()).isEqualTo(101L);
        assertThatThrownBy(() -> orderEmpService.getOrderDetails(1L, 11L, 101L)).isInstanceOf(InoutException.class);
        assertThatThrownBy(() -> orderEmpService.getOrderDetails(1L, null, 101L)).isInstanceOf(InoutException.class);
    }

    private static OrderDetail detail(String itemName) {
        return OrderDetail.builder().item(Item.builder().name(itemName).build()).build();
    }

    @Test
    @DisplayName("발주 취소 성공 - 상태가 취소로 변경되고 처리 시각이 기록된다")
    void cancelOrder_Success() {
        User user = User.builder().id(1L).build();

        OrderRequest order = OrderRequest.builder()
                .requestUser(user)
                .status(OrderStatus.REQUESTED)
                .build();

        given(orderRequestRepository.findByIdForUpdate(100L)).willReturn(Optional.of(order));

        orderEmpService.cancelOrder(1L, 100L);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getProcessDate()).isNotNull();
    }

    @Test
    @DisplayName("발주 취소 실패 - 이미 처리 중이거나 완료된 주문은 취소 불가")
    void cancelOrder_Fail_InvalidStatus() {
        User user = User.builder().id(1L).build();
        OrderRequest order = OrderRequest.builder()
                .requestUser(user)
                .status(OrderStatus.PARTIAL)
                .build();

        given(orderRequestRepository.findByIdForUpdate(100L)).willReturn(Optional.of(order));

        assertThatThrownBy(() -> orderEmpService.cancelOrder(1L, 100L))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("취소할 수 없습니다");
    }

    @Test
    @DisplayName("발주 취소 실패 - 점주가 승인·결제한 발주(본사 승인 대기)는 직원이 취소할 수 없고 그대로 남는다")
    void cancelOrder_Fail_AfterOwnerPaid() {
        User user = User.builder().id(1L).build();
        for (OrderStatus paid : new OrderStatus[] {OrderStatus.ORDERED, OrderStatus.PAID}) {
            OrderRequest order = OrderRequest.builder()
                    .requestUser(user)
                    .status(paid)
                    .totalPrice(30_000L)
                    .build();
            given(orderRequestRepository.findByIdForUpdate(100L)).willReturn(Optional.of(order));

            assertThatThrownBy(() -> orderEmpService.cancelOrder(1L, 100L))
                    .isInstanceOf(InoutException.class)
                    .extracting("code").isEqualTo(ErrorCode.INVALID_ORDER_STATUS);
            assertThat(order.getStatus()).isEqualTo(paid);
        }
    }

    @Test
    @DisplayName("발주 취소 실패 - 다른 직원의 발주는 취소할 수 없다")
    void cancelOrder_Fail_NotRequester() {
        OrderRequest order = OrderRequest.builder()
                .requestUser(User.builder().id(2L).build())
                .status(OrderStatus.REQUESTED)
                .build();
        given(orderRequestRepository.findByIdForUpdate(100L)).willReturn(Optional.of(order));

        assertThatThrownBy(() -> orderEmpService.cancelOrder(1L, 100L))
                .extracting("code").isEqualTo(ErrorCode.NOT_OWNER);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.REQUESTED);
    }

    @Test
    @DisplayName("직원 발주: 배송 요청 기한을 함께 저장하고, 지난 날이면 장바구니도 그대로 둔다")
    void submitOrderRequest_dueDate() {
        java.time.LocalDate today = java.time.LocalDate.now();
        Store store = Store.builder().name("본점").address("서울").build();
        User user = User.builder().id(1L).name("김직원").phone("010").store(store).build();
        Item item = Item.builder().itemId(100L).unitPrice(2000L).currentStock(50).build();
        org.mockito.Mockito.lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        org.mockito.Mockito.lenient().when(cartDetailRepository.findWithCartAndUserByIds(List.of(10L)))
                .thenReturn(List.of(CartDetail.builder().cart(Cart.builder().cartId(1L).user(user).build()).item(item).quantity(2).build()));
        org.mockito.Mockito.lenient().when(itemRepository.findByIdWithLock(100L)).thenReturn(Optional.of(item));

        assertThatThrownBy(() -> orderEmpService.submitOrderRequest(1L, OrderCreateRequest.builder().cartDetailIds(List.of(10L)).deliveryDueDate(today).build()))
                .extracting("resultCode").isEqualTo("INVALID_DUE_DATE");
        verify(cartDetailRepository, org.mockito.Mockito.never()).updateDeletedStatusInBatch(anyList());

        orderEmpService.submitOrderRequest(1L, OrderCreateRequest.builder().cartDetailIds(List.of(10L)).deliveryDueDate(today.plusDays(2)).build());
        ArgumentCaptor<OrderRequest> saved = ArgumentCaptor.forClass(OrderRequest.class);
        verify(orderRequestRepository).save(saved.capture());
        assertThat(saved.getValue().getDeliveryDueDate()).isEqualTo(today.plusDays(2));
    }
}
