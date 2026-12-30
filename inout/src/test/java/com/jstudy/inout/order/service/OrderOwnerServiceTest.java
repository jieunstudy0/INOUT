package com.jstudy.inout.order.service;

import com.jstudy.inout.payment.entity.DepositSource;
import com.jstudy.inout.notification.service.Notifier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.dto.OrderAdminResponse;
import com.jstudy.inout.order.dto.OwnerOrderModifyRequest;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.service.DepositService;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class OrderOwnerServiceTest {

    @Mock
    private Notifier notifier;

    @InjectMocks
    private OrderOwnerService orderOwnerService;

    @Mock private OrderRequestRepository orderRequestRepository;
    @Mock private OrderDetailRepository orderDetailRepository;
    @Mock private UserRepository userRepository;
    @Mock private ItemRepository itemRepository;
    @Mock private DepositService depositService;

    @Test
    @DisplayName("점주 발주 목록 - 조회 결과의 순서가 뒤바뀌어도 번호를 나눈 순서대로 보여 준다")
    void getStoreOrders_keepsOrder() {
        Store store = Store.builder().id(10L).name("1호점").build();
        User owner = User.builder().id(5L).name("점주").store(store).build();
        OrderRequest older = OrderRequest.builder().id(1L).requestUser(owner).status(OrderStatus.ORDERED).orderDetails(new ArrayList<>()).build();
        OrderRequest newer = OrderRequest.builder().id(3L).requestUser(owner).status(OrderStatus.ORDERED).orderDetails(new ArrayList<>()).build();
        given(userRepository.findById(5L)).willReturn(Optional.of(owner));
        given(orderRequestRepository.findOwnerOrderIds(10L, OrderStatus.ORDERED, PageRequest.of(0, 2)))
                .willReturn(new PageImpl<>(List.of(3L, 1L), PageRequest.of(0, 2), 5));
        given(orderRequestRepository.findAllWithDetailsByIdIn(List.of(3L, 1L))).willReturn(List.of(older, newer));

        var page = orderOwnerService.getStoreOrders(5L, OrderStatus.ORDERED, PageRequest.of(0, 2, Sort.by("requestDate")));

        assertThat(page.getContent()).extracting(OrderAdminResponse::getOrderRequestId).containsExactly(3L, 1L);
        assertThat(page.getTotalElements()).isEqualTo(5);
    }

    @Test
    @DisplayName("점주 수정·결제 승인 - 품목 삭제·수량 축소 후 재계산 금액만큼 예치금 차감하고 ORDERED로 전환한다")
    void modifyAndApprove_recalculatesTotalAndDeductsDeposit() {
        Store store = Store.builder().id(10L).name("1호점").address("서울").build();
        User owner = User.builder().id(5L).name("점주").store(store).build();
        User emp = User.builder().id(7L).name("직원").store(store).dailyDepositLimit(null).todayUsedDeposit(0L).build();

        Item keep = Item.builder().itemId(1L).name("생수").unitPrice(1000L).build();
        Item drop = Item.builder().itemId(2L).name("컵").unitPrice(500L).build();

        OrderDetail d1 = OrderDetail.builder()
                .orderDetailId(11L).item(keep).requestQuantity(10)
                .itemPriceSnapshot(1000L).status(OrderDetailStatus.WAITING).build();
        OrderDetail d2 = OrderDetail.builder()
                .orderDetailId(12L).item(drop).requestQuantity(4)
                .itemPriceSnapshot(500L).status(OrderDetailStatus.WAITING).build();

        OrderRequest order = OrderRequest.builder()
                .id(100L)
                .requestUser(emp)
                .status(OrderStatus.REQUESTED)
                .totalPrice(12_000L)
                .orderDetails(new ArrayList<>(List.of(d1, d2)))
                .build();
        d1 = OrderDetail.builder().orderDetailId(11L).item(keep).requestQuantity(10)
                .itemPriceSnapshot(1000L).status(OrderDetailStatus.WAITING).orderRequest(order).build();
        d2 = OrderDetail.builder().orderDetailId(12L).item(drop).requestQuantity(4)
                .itemPriceSnapshot(500L).status(OrderDetailStatus.WAITING).orderRequest(order).build();
        order.getOrderDetails().clear();
        order.getOrderDetails().add(d1);
        order.getOrderDetails().add(d2);

        given(userRepository.findById(5L)).willReturn(Optional.of(owner));
        given(orderRequestRepository.findByIdForUpdateWithDetails(100L)).willReturn(Optional.of(order));

        OwnerOrderModifyRequest request = OwnerOrderModifyRequest.builder()
                .items(List.of(OwnerOrderModifyRequest.ItemLine.builder().itemId(1L).quantity(3).build()))
                .build();

        Long resultId = orderOwnerService.modifyAndApprove(5L, 100L, request);

        assertThat(resultId).isEqualTo(100L);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ORDERED);
        assertThat(order.getTotalPrice()).isEqualTo(3_000L);
        assertThat(order.getOrderDetails()).hasSize(1);
        assertThat(order.getOrderDetails().get(0).getRequestQuantity()).isEqualTo(3);

        ArgumentCaptor<Long> amountCaptor = ArgumentCaptor.forClass(Long.class);
        verify(depositService).consumeDailyLimit(7L, 3_000L);
        verify(depositService).deductDeposit(eq(7L), eq(5L), amountCaptor.capture(), any(), eq(DepositSource.orderPayment(100L)));
        assertThat(amountCaptor.getValue()).isEqualTo(3_000L);
    }

    @Test
    @DisplayName("점주 수정·결제 승인 실패 - REQUESTED가 아니면 거부한다")
    void modifyAndApprove_rejectsNonRequested() {
        Store store = Store.builder().id(10L).name("1호점").build();
        User owner = User.builder().id(5L).name("점주").store(store).build();
        User emp = User.builder().id(7L).name("직원").store(store).build();
        OrderRequest order = OrderRequest.builder()
                .id(100L).requestUser(emp).status(OrderStatus.ORDERED).totalPrice(1000L)
                .orderDetails(new ArrayList<>()).build();

        given(userRepository.findById(5L)).willReturn(Optional.of(owner));
        given(orderRequestRepository.findByIdForUpdateWithDetails(100L)).willReturn(Optional.of(order));

        OwnerOrderModifyRequest request = OwnerOrderModifyRequest.builder()
                .items(List.of(OwnerOrderModifyRequest.ItemLine.builder().itemId(1L).quantity(1).build()))
                .build();

        assertThatThrownBy(() -> orderOwnerService.modifyAndApprove(5L, 100L, request))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("직원 기안");
    }

    @Test
    @DisplayName("본사에 승인 요청: 점주가 정한 배송 요청 기한이 저장되고, 비우면 직원이 적은 기한도 지워진다")
    void modifyAndApprove_savesDueDate() {
        java.time.LocalDate tomorrow = java.time.LocalDate.now().plusDays(1);
        OrderRequest order = draft(tomorrow.plusDays(5));
        orderOwnerService.modifyAndApprove(5L, 100L, request(tomorrow));
        assertThat(order.getDeliveryDueDate()).isEqualTo(tomorrow);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ORDERED);

        OrderRequest cleared = draft(tomorrow.plusDays(5));
        orderOwnerService.modifyAndApprove(5L, 100L, request(null));
        assertThat(cleared.getDeliveryDueDate()).isNull();
    }

    @Test
    @DisplayName("배송 요청 기한이 오늘이거나 지났거나 90일을 넘으면 결제하지 않는다")
    void modifyAndApprove_badDueDate_notPaid() {
        java.time.LocalDate today = java.time.LocalDate.now();
        for (java.time.LocalDate bad : List.of(today, today.minusDays(1), today.plusDays(91))) {
            OrderRequest order = draft(null);
            assertThatThrownBy(() -> orderOwnerService.modifyAndApprove(5L, 100L, request(bad)))
                    .extracting("resultCode").isEqualTo("INVALID_DUE_DATE");
            assertThat(order.getStatus()).isEqualTo(OrderStatus.REQUESTED);
        }
        org.mockito.Mockito.verifyNoInteractions(depositService);
        assertThat(OrderRequest.checkDueDate(today.plusDays(90), today)).isEqualTo(today.plusDays(90));
    }

    @Test
    @DisplayName("기안 반려는 사유가 있어야 하고, 사유가 직원에게 보이게 저장된다")
    void rejectDraft_requiresReason() {
        OrderRequest order = draft(null);
        for (String blank : new String[] {null, "  "}) {
            assertThatThrownBy(() -> orderOwnerService.rejectDraft(5L, 100L, com.jstudy.inout.order.dto.OrderRejectRequest.builder().reason(blank).build()))
                    .extracting("resultCode").isEqualTo("REJECT_REASON_REQUIRED");
        }
        assertThat(order.getStatus()).isEqualTo(OrderStatus.REQUESTED);

        orderOwnerService.rejectDraft(5L, 100L, com.jstudy.inout.order.dto.OrderRejectRequest.builder().reason(" 수량이 너무 많습니다 ").build());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(order.getRejectReason()).isEqualTo("수량이 너무 많습니다");
    }

    @Test
    @DisplayName("점주 발주 상세: 우리 매장 것만 보이고, 본사 재고는 넣지 않는다")
    void detail_storeScope_withoutHqStock() {
        OrderRequest order = draft(java.time.LocalDate.now().plusDays(3));
        given(orderRequestRepository.findWithDetailsGraphById(100L)).willReturn(Optional.of(order));

        var detail = orderOwnerService.getStoreOrderDetail(5L, 100L);
        assertThat(detail.getDeliveryDueDate()).isEqualTo(order.getDeliveryDueDate());
        assertThat(detail.getDestinationAddress()).isEqualTo("서울");
        assertThat(detail.getItems()).singleElement().satisfies(i -> {
            assertThat(i.getSubTotal()).isEqualTo(2_000L);
            assertThat(i.getHqStock()).as("본사 재고는 매장에 보이지 않는다").isNull();
        });

        given(userRepository.findById(5L)).willReturn(Optional.of(User.builder().id(5L).name("다른점주")
                .store(Store.builder().id(11L).name("2호점").build()).build()));
        assertThatThrownBy(() -> orderOwnerService.getStoreOrderDetail(5L, 100L)).extracting("resultCode").isEqualTo("CROSS_STORE_FORBIDDEN");
    }

    /** 1호점 직원이 올린 기안 (1,000원 × 2개) */
    private OrderRequest draft(java.time.LocalDate dueDate) {
        Store store = Store.builder().id(10L).name("1호점").build();
        User emp = User.builder().id(7L).name("직원").store(store).build();
        com.jstudy.inout.stock.entity.Item item = com.jstudy.inout.stock.entity.Item.builder().itemId(1L).name("원두").unitPrice(1000L).currentStock(50).build();
        OrderRequest order = OrderRequest.builder().id(100L).requestUser(emp).status(OrderStatus.REQUESTED).totalPrice(2000L)
                .destinationAddress("서울").deliveryDueDate(dueDate)
                .orderDetails(new ArrayList<>(List.of(com.jstudy.inout.order.entity.OrderDetail.builder().item(item).requestQuantity(2).itemPriceSnapshot(1000L).build())))
                .build();
        org.mockito.Mockito.lenient().when(userRepository.findById(5L)).thenReturn(Optional.of(User.builder().id(5L).name("점주").store(store).build()));
        org.mockito.Mockito.lenient().when(orderRequestRepository.findByIdForUpdateWithDetails(100L)).thenReturn(Optional.of(order));
        return order;
    }

    private static OwnerOrderModifyRequest request(java.time.LocalDate dueDate) {
        return OwnerOrderModifyRequest.builder().deliveryDueDate(dueDate)
                .items(List.of(OwnerOrderModifyRequest.ItemLine.builder().itemId(1L).quantity(2).build())).build();
    }
}
