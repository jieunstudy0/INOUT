package com.jstudy.inout.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.order.dto.OrderProcessRequest;
import com.jstudy.inout.order.dto.OrderProcessRequest.ItemStatusUpdate;
import com.jstudy.inout.order.entity.InboundStage;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import com.jstudy.inout.stock.entity.StockReceivingHistory;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockReceivingHistoryRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 본사 구매 발주(AI 초안)는 고른 품목만 승인하고, 협력사 → 본사 창고 입고로 끝난다.
 * <ul>
 *   <li>일부만 승인해도 입고 배송이 만들어진다 (예전: 승인 완료일 때만 만들어 "배송 정보를 찾을 수 없습니다"로 실패)</li>
 *   <li>[입고 완료]를 누르면 승인한 수량만큼 본사 재고가 늘고 입고 이력이 남는다 (예전: 배송만 완료, 재고 그대로)</li>
 * </ul>
 */
@SpringBootTest
@ActiveProfiles("test")
class HqInboundFlowTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private OrderAdmService orderAdmService;
    @Autowired private HqInboundService hqInboundService;
    @Autowired private com.jstudy.inout.common.config.OrderTypeColumnRunner orderTypeColumnRunner;
    @Autowired private jakarta.persistence.EntityManager entityManager;
    @Autowired private DeliveryService deliveryService;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private OrderDetailRepository detailRepository;
    @Autowired private DeliveryRepository deliveryRepository;
    @Autowired private StockReceivingHistoryRepository receivingRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private HqPurchaseService hqPurchaseService;
    @Autowired private com.jstudy.inout.stock.service.VendorAdmService vendorAdmService;
    @Autowired private com.jstudy.inout.common.config.OrderStatusRenameRunner orderStatusRenameRunner;
    @Autowired private HqProductionService hqProductionService;
    @Autowired private HqSupplierReplyService hqSupplierReplyService;
    @Autowired private HqInboundViewService hqInboundViewService;
    @Autowired private com.jstudy.inout.stock.service.FactoryAdmService factoryAdmService;
    @Autowired private com.jstudy.inout.stock.service.StockAdmService stockAdmService;
    @Autowired private com.jstudy.inout.stock.repository.VendorRepository vendorRepository;
    private final java.util.List<Long> vendorIds = new java.util.ArrayList<>();
    private final java.util.List<Long> extraOrderIds = new java.util.ArrayList<>();

    @Autowired private com.jstudy.inout.stock.repository.ItemSupplyCostRepository itemSupplyCostRepository;
    @Autowired private com.jstudy.inout.stock.service.ItemCostService itemCostService;

    private TransactionTemplate tx;
    private User admin;
    private ItemCategory category;
    private Item beans;
    private Item milk;
    private OrderRequest order;
    private Long beansLine;
    private Long milkLine;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        tx.executeWithoutResult(s -> {
            admin = userRepository.save(User.builder().email("hq-" + suffix + "@inout-test.com").password("pw")
                    .name("본사").phone("010-0000-0000").birthday(LocalDate.of(1985, 1, 1)).build());
            category = categoryRepository.save(ItemCategory.builder().categoryName("입고-" + suffix).build());
            beans = itemRepository.save(item("원두-" + suffix, 5));
            milk = itemRepository.save(item("우유-" + suffix, 8));
            order = orderRepository.save(OrderRequest.builder().requestUser(admin).status(OrderStatus.REQUESTED)
                    .orderType(com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)
                    .totalPrice(30 * 1_000L + 20 * 1_000L).requestDate(LocalDateTime.now())
                    .receiverName("(AI 초안)").receiverPhone("미정").destinationAddress("미정 - 발주 확정 전 수정 필요")
                    .build());
            beansLine = detailRepository.save(line(beans, 30)).getOrderDetailId();
            milkLine = detailRepository.save(line(milk, 20)).getOrderDetailId();
        });
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(s -> {
            for (Long id : extraOrderIds) {
                deliveryRepository.findByOrderRequest_Id(id).ifPresent(deliveryRepository::delete);
                OrderRequest extra = orderRepository.findById(id).orElse(null);
                if (extra != null) {
                    detailRepository.deleteAll(extra.getOrderDetails());
                    orderRepository.delete(extra);
                }
            }
            deliveryRepository.findByOrderRequest_Id(order.getId()).ifPresent(deliveryRepository::delete);
            for (Item i : List.of(beans, milk)) {
                receivingRepository.deleteAll(receivingRepository.findAllByItem_ItemId(i.getItemId()));
            }
            detailRepository.deleteAllById(List.of(beansLine, milkLine));
            orderRepository.deleteById(order.getId());
            itemSupplyCostRepository.deleteAll(itemSupplyCostRepository.findByItemIds(List.of(beans.getItemId(), milk.getItemId())));
            itemRepository.deleteAllById(List.of(beans.getItemId(), milk.getItemId()));
            vendorRepository.deleteAllById(vendorIds);
            categoryRepository.deleteById(category.getCategoryId());
            userRepository.deleteById(admin.getId());
        });
    }

    @Test
    @DisplayName("고른 품목만 승인하면 협력사 수락을 기다리고, 수락하면 입고 배송이 생기며, 입고 완료 때 승인한 수량만 본사 재고에 더해진다")
    void approvePicked_thenReceive_addsOnlyApprovedStock() {
        orderAdmService.processOrderItems(order.getId(), new OrderProcessRequest(List.of(
                new ItemStatusUpdate(beansLine, OrderDetailStatus.APPROVED, null),
                new ItemStatusUpdate(milkLine, OrderDetailStatus.REJECTED, null)), null), admin.getId());

        assertThat(deliveryRepository.findByOrderRequest_Id(order.getId())).as("수락 전에는 오고 있는 물건이 없다").isEmpty();
        hqSupplierReplyService.accept(order.getId(), admin.getId());

        Delivery inbound = deliveryRepository.findByOrderRequest_Id(order.getId()).orElseThrow();
        assertThat(inbound.getStatus()).isEqualTo(DeliveryStatus.SHIPPING);
        assertThat(inbound.getDestinationAddress()).contains("본사 중앙창고");
        OrderRequest afterApprove = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(afterApprove.getStatus()).isEqualTo(OrderStatus.PARTIAL);
        assertThat(afterApprove.getTotalPrice()).isEqualTo(30 * 1_000L);   // 고른 품목 금액만

        hqInboundService.receive(order.getId(), admin.getId());

        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 30);
        assertThat(itemRepository.findById(milk.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(8);
        assertThat(receivingRepository.findAllByItem_ItemId(beans.getItemId()))
                .singleElement().extracting(StockReceivingHistory::getReceivingQuantity).isEqualTo(30);
        assertThat(receivingRepository.findAllByItem_ItemId(milk.getItemId())).isEmpty();
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(deliveryRepository.findByOrderRequest_Id(order.getId()).orElseThrow().getStatus())
                .isEqualTo(DeliveryStatus.COMPLETED);
    }

    @Test
    @DisplayName("입고는 한 번만 된다. 배송 완료만 누르는 길로는 본사 구매 발주를 끝낼 수 없다")
    void receiveTwice_andPlainComplete_areRejected() {
        orderAdmService.processOrderItems(order.getId(), new OrderProcessRequest(List.of(
                new ItemStatusUpdate(beansLine, OrderDetailStatus.APPROVED, null),
                new ItemStatusUpdate(milkLine, OrderDetailStatus.REJECTED, null)), null), admin.getId());
        hqSupplierReplyService.accept(order.getId(), admin.getId());

        assertThatThrownBy(() -> deliveryService.completeDelivery(order.getId(), null))
                .isInstanceOf(InoutException.class).hasMessageContaining("입고 완료");

        hqInboundService.receive(order.getId(), admin.getId());
        assertThatThrownBy(() -> hqInboundService.receive(order.getId(), admin.getId()))
                .isInstanceOf(InoutException.class).hasMessageContaining("이미 입고");
        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 30);
    }

    @Test
    @DisplayName("검수: 덜 받고 [남은 수량 취소]를 고르면 받은 만큼만 본사 재고가 늘고 입고가 닫힌다")
    void inspect_partialReceive_addsOnlyReceived() {
        approveBeansRejectMilk();

        hqInboundService.receive(order.getId(), admin.getId(), java.util.Map.of(beansLine, 25), true);

        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 25);
        assertThat(detailRepository.findById(beansLine).orElseThrow().getReceivedQuantity()).isEqualTo(25);
        assertThat(receivingRepository.findAllByItem_ItemId(beans.getItemId()))
                .singleElement().satisfies(h -> {
                    assertThat(h.getReceivingQuantity()).isEqualTo(25);
                    assertThat(h.getMemo()).contains("발주 30개 중 이번 25개");
                });
        assertThat(orderAdmService.getOrderDetail(order.getId()).getInboundStatusLabel()).contains("덜 받은 품목 1개");
    }

    @Test
    @DisplayName("검수: 발주보다 많이 받았다고 하거나 승인하지 않은 품목을 넣으면 거절되고 재고는 그대로다")
    void inspect_invalidQuantity_rejectedWithoutChange() {
        approveBeansRejectMilk();

        assertThatThrownBy(() -> hqInboundService.receive(order.getId(), admin.getId(), java.util.Map.of(beansLine, 31)))
                .isInstanceOf(InoutException.class).hasMessageContaining("남은 수량(30개) 이하");
        assertThatThrownBy(() -> hqInboundService.receive(order.getId(), admin.getId(),
                java.util.Map.of(beansLine, 30, milkLine, 5)))
                .isInstanceOf(InoutException.class).hasMessageContaining("승인한 품목이 아닙니다");
        assertThatThrownBy(() -> hqInboundService.receive(order.getId(), admin.getId(), java.util.Map.of()))
                .isInstanceOf(InoutException.class).hasMessageContaining("받은 수량을 입력");

        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5);
        assertThat(receivingRepository.findAllByItem_ItemId(beans.getItemId())).isEmpty();
        assertThat(deliveryRepository.findByOrderRequest_Id(order.getId()).orElseThrow().getStatus())
                .isEqualTo(DeliveryStatus.SHIPPING);
    }

    @Test
    @DisplayName("보류: 고른 것만 승인하고 나머지를 대기로 두면 아직 초안이라 협력사 답을 받을 수 없고, 나머지를 정하면 수락 대기가 된다")
    void hold_rest_delaysInboundUntilDecided() {
        orderAdmService.processOrderItems(order.getId(), new OrderProcessRequest(List.of(
                new ItemStatusUpdate(beansLine, OrderDetailStatus.APPROVED, null)), null), admin.getId());

        assertThat(deliveryRepository.findByOrderRequest_Id(order.getId())).isEmpty();
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PARTIAL);
        assertThat(detailRepository.findById(milkLine).orElseThrow().getStatus()).isEqualTo(OrderDetailStatus.WAITING);
        assertThat(orderAdmService.getOrderDetail(order.getId()).getInboundStatusLabel()).isEqualTo("품목 검토 중");
        assertThat(stageOf(order.getId())).isEqualTo(InboundStage.DRAFT);
        assertThatThrownBy(() -> hqSupplierReplyService.accept(order.getId(), admin.getId())).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.INVALID_ORDER_STATUS);

        orderAdmService.processOrderItems(order.getId(), new OrderProcessRequest(List.of(
                new ItemStatusUpdate(milkLine, OrderDetailStatus.REJECTED, null)), null), admin.getId());

        assertThat(stageOf(order.getId())).isEqualTo(InboundStage.REQUESTED);
        assertThat(deliveryRepository.findByOrderRequest_Id(order.getId())).isEmpty();
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getTotalPrice()).isEqualTo(30 * 1_000L);
    }

    @Test
    @DisplayName("종류 칸이 비어 있던 예전 발주: 모든 품목이 AI 제안이면 시작할 때 본사 구매 발주로 채운다")
    void legacyOrder_typeBackfilledOnStartup() {
        tx.executeWithoutResult(t -> entityManager.createQuery("UPDATE OrderRequest o SET o.orderType = null WHERE o.id = :id")
                .setParameter("id", order.getId()).executeUpdate());

        orderTypeColumnRunner.run(null);

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getOrderType())
                .isEqualTo(com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE);
    }

    private void approveBeansRejectMilk() {
        orderAdmService.processOrderItems(order.getId(), new OrderProcessRequest(List.of(
                new ItemStatusUpdate(beansLine, OrderDetailStatus.APPROVED, null),
                new ItemStatusUpdate(milkLine, OrderDetailStatus.REJECTED, null)), null), admin.getId());
        hqSupplierReplyService.accept(order.getId(), admin.getId());
    }

    private Item item(String name, int stock) {
        return Item.builder().name(name).category(category).unitPrice(1_000L).currentStock(stock)
                .minStockLevel(10).deleted(false).build();
    }

    private OrderDetail line(Item item, int qty) {
        return OrderDetail.builder().orderRequest(order).item(item).requestQuantity(qty)
                .itemPriceSnapshot(1_000L).status(OrderDetailStatus.WAITING).isAiSuggested(true)
                .aiReason("테스트 근거").build();
    }

    // ── 부분 입고: 남은 수량 기다리기 ─────────────────────────────────

    @Test
    @DisplayName("부분 입고: 남은 수량을 기다리면 입고 대기로 남고, 나중에 남은 수량만 더 받을 수 있으며 다 받으면 입고 완료된다")
    void partialReceive_waitRest_thenReceiveRest() {
        approveBeansRejectMilk();

        hqInboundService.receive(order.getId(), admin.getId(), java.util.Map.of(beansLine, 25), false);

        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 25);
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isNotEqualTo(OrderStatus.COMPLETED);
        assertThat(deliveryRepository.findByOrderRequest_Id(order.getId()).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.SHIPPING);
        assertThat(orderAdmService.getOrderDetail(order.getId()).getInboundStatusLabel()).contains("일부 입고", "남은 5개");
        assertThat(onOrderOf(beans)).isEqualTo(5);   // 아직 안 들어온 5개는 주문 중으로 센다

        // 남은 수량보다 많이는 못 받는다
        assertThatThrownBy(() -> hqInboundService.receive(order.getId(), admin.getId(), java.util.Map.of(beansLine, 6), false))
                .isInstanceOf(InoutException.class).hasMessageContaining("남은 수량(5개) 이하");

        hqInboundService.receive(order.getId(), admin.getId(), java.util.Map.of(beansLine, 5), false);

        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 30);
        assertThat(detailRepository.findById(beansLine).orElseThrow().getReceivedQuantity()).isEqualTo(30);
        assertThat(receivingRepository.findAllByItem_ItemId(beans.getItemId())).hasSize(2);
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(onOrderOf(beans)).isZero();
    }

    @Test
    @DisplayName("부분 입고: 받은 게 하나도 없으면 기다리기는 거절, [남은 수량 취소]면 재고 그대로 입고를 닫는다")
    void receiveNothing_requiresClose() {
        approveBeansRejectMilk();

        assertThatThrownBy(() -> hqInboundService.receive(order.getId(), admin.getId(), java.util.Map.of(beansLine, 0), false))
                .isInstanceOf(InoutException.class).hasMessageContaining("남은 수량 취소");

        hqInboundService.receive(order.getId(), admin.getId(), java.util.Map.of(beansLine, 0), true);

        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5);
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(onOrderOf(beans)).isZero();
    }

    // ── 주문 중 수량 ───────────────────────────────────────────────

    @Test
    @DisplayName("주문 중 수량: 입고 제안 중이면 전부, 반려한 품목은 0, 입고 완료하면 0")
    void onOrder_countsProposalAndApprovedOnly() {
        assertThat(onOrderOf(beans)).isEqualTo(30);   // 제안(REQUESTED) 중
        assertThat(onOrderOf(milk)).isEqualTo(20);

        approveBeansRejectMilk();
        assertThat(onOrderOf(beans)).isEqualTo(30);   // 승인 · 입고 대기
        assertThat(onOrderOf(milk)).isZero();         // 반려

        hqInboundService.receive(order.getId(), admin.getId());
        assertThat(onOrderOf(beans)).isZero();        // 다 받음
    }

    // ── 입고 요청 직접 작성 ─────────────────────────────────────────

    @Test
    @DisplayName("직접 작성: 만들면 협력사 수락 대기가 되고, 수락하면 본사 중앙창고 배송이 시작되며, 받으면 본사 재고가 는다")
    void manualRequest_createsApprovedInbound() {
        List<Long> ids = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(
                        new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), null, 10),
                        new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), null, 4)),
                "신상품 첫 입고")).orderIds();
        extraOrderIds.addAll(ids);
        assertThat(ids).hasSize(1);   // 둘 다 주 협력사(기본) → 한 건
        Long id = ids.get(0);

        OrderRequest created = orderRepository.findById(id).orElseThrow();
        assertThat(created.getStatus()).isEqualTo(OrderStatus.APPROVED);
        assertThat(created.getOrderType()).isEqualTo(com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE);
        assertThat(created.getTotalPrice()).isEqualTo(14 * 1_000L);
        assertThat(created.getMemo()).contains("[직접 작성]", "신상품 첫 입고");
        assertThat(stageOf(id)).isEqualTo(InboundStage.REQUESTED);
        assertThat(deliveryRepository.findByOrderRequest_Id(id)).isEmpty();
        assertThatThrownBy(() -> hqInboundService.receive(id, admin.getId())).hasMessageContaining("협력사 수락");
        hqSupplierReplyService.accept(id, admin.getId());

        Delivery inbound = deliveryRepository.findByOrderRequest_Id(id).orElseThrow();
        assertThat(inbound.getStatus()).isEqualTo(DeliveryStatus.SHIPPING);
        assertThat(inbound.getDestinationAddress()).contains("본사 중앙창고");
        assertThat(onOrderOf(beans)).isEqualTo(30 + 10);   // AI 제안 30 + 직접 10

        hqInboundService.receive(id, admin.getId());
        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 10);
        assertThat(itemRepository.findById(milk.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(8 + 4);
    }

    @Test
    @DisplayName("직접 작성: 같은 상품 두 줄은 거절되고 아무것도 만들어지지 않는다")
    void manualRequest_duplicateItem_rejected() {
        long before = orderRepository.count();
        assertThatThrownBy(() -> hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(
                        new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), null, 10),
                        new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), null, 3)),
                null)))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.HQ_PURCHASE_INVALID);
        assertThat(orderRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("직접 작성 세부: 입고 구분·희망 입고일·품목별 요청 사항이 저장되고, [한 번에 받기]면 덜 왔을 때 기다릴 수 없고 받은 만큼만 입고하고 닫는다")
    void manualRequest_details_andNoPartial() {
        java.time.LocalDate desired = java.time.LocalDate.now().plusDays(10);   // 기본 협력사 입고 7일보다 늦게
        List<Long> ids = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), null, 10, " 유통기한 6개월 이상 ")),
                null,
                com.jstudy.inout.order.entity.InboundPurpose.NEW_ITEM,
                false,
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Schedule(null, desired)))).orderIds();
        extraOrderIds.addAll(ids);
        Long id = ids.get(0);

        Long[] lineId = new Long[1];
        tx.executeWithoutResult(st -> {
            OrderRequest o = orderRepository.findById(id).orElseThrow();
            assertThat(o.getInboundPurpose()).isEqualTo(com.jstudy.inout.order.entity.InboundPurpose.NEW_ITEM);
            assertThat(o.getDesiredInboundDate()).isEqualTo(desired);
            assertThat(o.expectedInboundAt().toLocalDate()).isEqualTo(desired);
            assertThat(o.allowsPartialInbound()).isFalse();
            assertThat(o.getOrderDetails().get(0).getLineNote()).isEqualTo("유통기한 6개월 이상");
            lineId[0] = o.getOrderDetails().get(0).getOrderDetailId();
        });

        hqSupplierReplyService.accept(id, admin.getId());
        // 10개 중 6개만 왔는데 '기다리기' → 거절, 재고 그대로
        assertThatThrownBy(() -> hqInboundService.receive(id, admin.getId(), java.util.Map.of(lineId[0], 6), false))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.INVALID_RECEIVED_QUANTITY);
        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5);

        // '남은 수량 취소'면 받은 6개만 입고하고 닫힌다
        hqInboundService.receive(id, admin.getId(), java.util.Map.of(lineId[0], 6), true);
        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 6);
        assertThat(orderRepository.findById(id).orElseThrow().getStatus()).isEqualTo(OrderStatus.COMPLETED);
    }

    @Test
    @DisplayName("직접 작성 세부: 희망 입고일이 협력사 입고 기간보다 이르거나, 요청에 없는 협력사의 일정이면 거절되고 아무것도 만들어지지 않는다")
    void manualRequest_desiredDate_rejected() {
        long before = orderRepository.count();
        var line = List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), null, 10));

        assertThatThrownBy(() -> hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                line, null, null, null,
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Schedule(null, java.time.LocalDate.now().plusDays(3))))))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.HQ_PURCHASE_INVALID);

        com.jstudy.inout.stock.entity.Vendor[] other = new com.jstudy.inout.stock.entity.Vendor[1];
        tx.executeWithoutResult(st -> other[0] = vendor("일정만", 1));
        assertThatThrownBy(() -> hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                line, null, null, null,
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Schedule(other[0].getId(), java.time.LocalDate.now().plusDays(9))))))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.HQ_PURCHASE_INVALID);

        assertThat(orderRepository.count()).isEqualTo(before);
    }

    private InboundStage stageOf(Long id) {
        return hqInboundViewService.getDetail(id).stage();
    }

    private List<Long> listed(InboundStage... stages) {
        return hqInboundViewService.getList(List.of(stages), null).rows().stream().map(com.jstudy.inout.order.dto.InboundDtos.Row::id).toList();
    }

    @Test
    @DisplayName("입고 검색: 요청번호·둘째 품목·협력사·작성자로 찾고, 단계별 건수도 찾은 것만 센다. 다른 단계의 것은 건수로만 보인다")
    void inboundList_search() {
        Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), null, 3)), null)).orderIds().get(0);
        extraOrderIds.add(id);
        var both = List.of(InboundStage.DRAFT, InboundStage.REQUESTED);

        assertThat(found(both, " #" + id + " ")).containsExactly(id);
        assertThat(found(both, beans.getName().toUpperCase())).containsExactlyInAnyOrder(id, order.getId());
        assertThat(found(both, milk.getName())).as("첫 품목이 아니어도 찾는다").containsExactly(order.getId());
        assertThat(found(both, hqInboundViewService.getDetail(id).order().getVendorName())).contains(id);
        // 협력사 이름에도 "본사"가 들어 있어, 작성자만 다른 이름으로 바꿔 본다
        tx.executeWithoutResult(t -> entityManager.createQuery("UPDATE User u SET u.name = '한담당' WHERE u.id = :id")
                .setParameter("id", admin.getId()).executeUpdate());
        assertThat(found(both, "한담당")).as("AI 초안은 작성자 이름이 보이지 않으므로 이름으로 찾지 않는다").contains(id).doesNotContain(order.getId());
        assertThat(found(both, "없는 품목 이름")).isEmpty();

        var onlyRequested = hqInboundViewService.getList(List.of(InboundStage.REQUESTED), milk.getName());
        assertThat(onlyRequested.rows()).isEmpty();
        assertThat(onlyRequested.counts()).containsEntry(InboundStage.DRAFT, 1L).containsEntry(InboundStage.REQUESTED, 0L);
    }

    private List<Long> found(List<InboundStage> stages, String keyword) {
        return hqInboundViewService.getList(stages, keyword).rows().stream().map(com.jstudy.inout.order.dto.InboundDtos.Row::id).toList();
    }

    @Test
    @DisplayName("입고 목록: AI 초안과 보낸 요청은 입고 요청에, 협력사가 수락하면 입고 예정에, 받으면 입고 완료에만 나온다. 매장 발주는 어디에도 없다")
    void inboundList_byStage() {
        Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), null, 3)), "행사용")).orderIds().get(0);
        extraOrderIds.add(id);
        Long storeOrder = tx.execute(t -> orderRepository.save(OrderRequest.builder().requestUser(admin).status(OrderStatus.APPROVED)
                .totalPrice(1L).requestDate(LocalDateTime.now()).build()).getId());
        extraOrderIds.add(storeOrder);

        assertThat(listed(InboundStage.DRAFT)).contains(order.getId()).doesNotContain(id);
        assertThat(listed(InboundStage.REQUESTED)).contains(id).doesNotContain(order.getId());
        assertThat(listed(InboundStage.DRAFT, InboundStage.REQUESTED)).contains(id, order.getId());
        var row = hqInboundViewService.getList(List.of(InboundStage.REQUESTED), null).rows().stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
        assertThat(row.ai()).isFalse();
        assertThat(row.statusLabel()).isEqualTo("협력사 수락 대기");
        assertThat(row.firstItemName()).isEqualTo(beans.getName());
        assertThat(row.totalQuantity()).isEqualTo(3);
        assertThat(hqInboundViewService.getDetail(id).memo()).as("시스템 표시는 빼고 적은 말만").isEqualTo("행사용");
        assertThat(hqInboundViewService.getDetail(order.getId()).ai()).isTrue();

        hqSupplierReplyService.accept(id, admin.getId());
        assertThat(listed(InboundStage.ACCEPTED)).contains(id);
        assertThat(listed(InboundStage.DRAFT, InboundStage.REQUESTED, InboundStage.COMPLETED)).doesNotContain(id);

        hqInboundService.receive(id, admin.getId());
        assertThat(listed(InboundStage.COMPLETED)).contains(id);
        assertThat(listed(InboundStage.ACCEPTED)).doesNotContain(id);
        assertThat(hqInboundViewService.getDetail(id).completedByName()).isEqualTo("본사");

        assertThat(listed(InboundStage.values())).doesNotContain(storeOrder);
        assertThatThrownBy(() -> hqInboundViewService.getDetail(storeOrder)).hasMessageContaining("입고 요청을 찾을 수 없습니다");
        assertThat(orderAdmService.getAllOrders(null, com.jstudy.inout.order.entity.OrderType.STORE_ORDER))
                .extracting("orderRequestId").contains(storeOrder).doesNotContain(id);
    }

    @Test
    @DisplayName("협력사 거절: 이유를 남기고 닫히며 주문 중 수량에서 빠진다. 수락한 뒤에는 거절할 수 없고, 두 번 답할 수 없다")
    void supplierDecline() {
        int before = onOrderOf(milk);
        java.util.function.Supplier<Long> create = () -> {
            Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                    List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), null, 7)), null)).orderIds().get(0);
            extraOrderIds.add(id);
            return id;
        };
        var stageError = com.jstudy.inout.common.exception.ErrorCode.INVALID_ORDER_STATUS;
        Long declined = create.get();
        assertThat(onOrderOf(milk)).isEqualTo(before + 7);

        hqSupplierReplyService.decline(declined, admin.getId(), " 품절 ");
        assertThat(stageOf(declined)).isEqualTo(InboundStage.CLOSED);
        assertThat(hqInboundViewService.getDetail(declined).order().getRejectReason()).isEqualTo("협력사 거절: 품절");
        assertThat(hqInboundViewService.getDetail(declined).order().getInboundStatusLabel()).isEqualTo("협력사 거절");
        assertThat(onOrderOf(milk)).isEqualTo(before);
        assertThat(deliveryRepository.findByOrderRequest_Id(declined)).isEmpty();
        assertThatThrownBy(() -> hqSupplierReplyService.accept(declined, admin.getId())).extracting("code").isEqualTo(stageError);

        Long accepted = create.get();
        hqSupplierReplyService.accept(accepted, admin.getId());
        assertThatThrownBy(() -> hqSupplierReplyService.decline(accepted, admin.getId(), "늦음")).extracting("code").isEqualTo(stageError);
        assertThatThrownBy(() -> hqSupplierReplyService.accept(accepted, admin.getId())).extracting("code").isEqualTo(stageError);
        assertThat(stageOf(accepted)).isEqualTo(InboundStage.ACCEPTED);
    }

    @Test
    @DisplayName("공장 요청은 [생산 시작]이 수락이다. 협력사 답으로 바꿀 수 없고, 답 단계가 생기기 전의 협력사 요청은 수락한 것으로 본다")
    void stage_factoryAndLegacy() {
        com.jstudy.inout.stock.entity.Vendor[] f = new com.jstudy.inout.stock.entity.Vendor[1];
        tx.executeWithoutResult(st -> {
            f[0] = factory("수락공장", 3);
            itemRepository.findById(beans.getItemId()).orElseThrow().assignFactory(f[0]);
        });
        List<Long> ids = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(List.of(
                new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), f[0].getId(), 2),
                new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), null, 2)), null)).orderIds();
        extraOrderIds.addAll(ids);
        Long production = ids.stream().filter(i -> hqInboundViewService.getDetail(i).order().isProduction()).findFirst().orElseThrow();
        Long legacy = ids.stream().filter(i -> !i.equals(production)).findFirst().orElseThrow();

        assertThat(stageOf(production)).isEqualTo(InboundStage.REQUESTED);
        assertThatThrownBy(() -> hqSupplierReplyService.accept(production, admin.getId())).isInstanceOf(InoutException.class);
        hqProductionService.start(production, admin.getId());
        assertThat(stageOf(production)).isEqualTo(InboundStage.ACCEPTED);

        tx.executeWithoutResult(st -> entityManager.createQuery("update OrderRequest o set o.supplierReply = null where o.id = :id")
                .setParameter("id", legacy).executeUpdate());
        assertThat(stageOf(legacy)).isEqualTo(InboundStage.ACCEPTED);
        assertThat(orderRepository.findById(legacy).orElseThrow().isReadyToShipToHq()).isTrue();   // 다시 묻지 않고 배송을 시작할 수 있다
        tx.executeWithoutResult(st -> itemRepository.findById(beans.getItemId()).orElseThrow().assignFactory(null));
    }

    // ── 자체 공장 생산 요청 ─────────────────────────────────────

    private com.jstudy.inout.stock.entity.Vendor factory(String name, int days) {
        com.jstudy.inout.stock.entity.Vendor v = vendorRepository.save(com.jstudy.inout.stock.entity.Vendor.builder()
                .name(name + "-" + UUID.randomUUID().toString().substring(0, 6)).leadTimeDays(days)
                .type(com.jstudy.inout.stock.entity.VendorType.FACTORY).build());
        vendorIds.add(v.getId());
        return v;
    }

    @Test
    @DisplayName("생산 요청: 생산 공장을 고르면 구매 발주와 따로 생산 요청이 만들어지고, 입고 때 받은 품목마다 로트 번호가 없거나 유통기한이 지났으면 거절, 로트를 적으면 재고와 이력에 남는다")
    void factoryRequest_split_andLotRequired() {
        com.jstudy.inout.stock.entity.Vendor[] f = new com.jstudy.inout.stock.entity.Vendor[1];
        tx.executeWithoutResult(st -> {
            f[0] = factory("인천공장", 3);
            Item b = itemRepository.findById(beans.getItemId()).orElseThrow();
            b.assignFactory(f[0]);
            var options = HqPurchaseService.vendorOptions(b, new com.jstudy.inout.stock.service.ItemCostService.Costs(java.util.Map.of()));
            assertThat(options.get(0).vendorId()).isEqualTo(f[0].getId());   // 공장이 기본 공급처
            assertThat(options.get(0).factory()).isTrue();
            assertThat(options.get(1).primary()).isTrue();
        });

        List<Long> ids = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(
                        new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), f[0].getId(), 10),   // 원두는 공장에서
                        new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), null, 4)),            // 우유는 협력사에서
                null)).orderIds();
        extraOrderIds.addAll(ids);
        assertThat(ids).hasSize(2);

        Long[] made = new Long[2];   // [생산 요청 id, 그 줄 id]
        tx.executeWithoutResult(st -> {
            for (Long id : ids) {
                OrderRequest o = orderRepository.findById(id).orElseThrow();
                if (o.isProduction()) {
                    made[0] = id;
                    made[1] = o.getOrderDetails().get(0).getOrderDetailId();
                    assertThat(o.getMemo()).startsWith("[생산 요청]");
                } else {
                    assertThat(o.getMemo()).startsWith("[직접 작성]");
                }
            }
        });
        assertThat(made[0]).isNotNull();

        // 단계가 생기기 전에 만든 생산 요청처럼 만든다: 단계·출고 로트가 비어 있고 배송은 이미 있음 → 입고 때 로트를 꼭 적어야 한다
        hqProductionService.start(made[0], admin.getId());
        hqProductionService.ship(made[0], admin.getId(), ship(made[1], "임시", null));
        tx.executeWithoutResult(st -> {
            entityManager.createQuery("update OrderRequest o set o.productionStage = null where o.id = :id").setParameter("id", made[0]).executeUpdate();
            entityManager.createQuery("update OrderDetail d set d.lotNo = null where d.orderDetailId = :id").setParameter("id", made[1]).executeUpdate();
        });

        // 로트 번호 없이 → 거절, 재고 그대로
        assertThatThrownBy(() -> hqInboundService.receive(made[0], admin.getId(), java.util.Map.of(made[1], 10), false,
                java.util.Map.of(made[1], new HqInboundService.Lot("  ", null))))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.INVALID_RECEIVED_QUANTITY);
        // 유통기한이 지났으면 → 거절
        assertThatThrownBy(() -> hqInboundService.receive(made[0], admin.getId(), java.util.Map.of(made[1], 10), false,
                java.util.Map.of(made[1], new HqInboundService.Lot("L1", java.time.LocalDate.now().minusDays(1)))))
                .isInstanceOf(InoutException.class);
        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5);

        java.time.LocalDate exp = java.time.LocalDate.now().plusMonths(6);
        hqInboundService.receive(made[0], admin.getId(), java.util.Map.of(made[1], 10), false,
                java.util.Map.of(made[1], new HqInboundService.Lot(" L20261201-1 ", exp)));
        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 10);
        var history = receivingRepository.findAllByItem_ItemId(beans.getItemId()).stream()
                .filter(h -> "L20261201-1".equals(h.getLotNo())).toList();
        assertThat(history).hasSize(1);
        assertThat(history.get(0).getExpiryDate()).isEqualTo(exp);
        assertThat(history.get(0).getMemo()).contains("공장 생산 입고", "로트 L20261201-1");
        tx.executeWithoutResult(st -> itemRepository.findById(beans.getItemId()).orElseThrow().assignFactory(null));
    }

    private static com.jstudy.inout.order.dto.ProductionShipRequest ship(Long lineId, String lotNo, java.time.LocalDate expiry) {
        return new com.jstudy.inout.order.dto.ProductionShipRequest(
                List.of(new com.jstudy.inout.order.dto.ProductionShipRequest.Line(lineId, lotNo, expiry)));
    }

    @Test
    @DisplayName("생산 단계: 생산 대기 → 생산 중 → 공장 출고 순서로만 넘어가고, 배송은 출고 때 시작하며, 출고 때 적은 로트가 입고 이력까지 이어진다")
    void productionStages_inOrder_deliveryStartsOnShip() {
        tx.executeWithoutResult(st -> itemRepository.findById(beans.getItemId()).orElseThrow().assignFactory(factory("단계공장", 3)));
        Long factoryId = vendorIds.get(vendorIds.size() - 1);
        Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), factoryId, 10)), null)).orderIds().get(0);
        extraOrderIds.add(id);
        Long[] line = new Long[1];
        tx.executeWithoutResult(st -> line[0] = orderRepository.findById(id).orElseThrow().getOrderDetails().get(0).getOrderDetailId());
        var WAITING = com.jstudy.inout.order.entity.ProductionStage.WAITING;
        var IN_PROGRESS = com.jstudy.inout.order.entity.ProductionStage.IN_PROGRESS;
        var SHIPPED = com.jstudy.inout.order.entity.ProductionStage.SHIPPED;
        var stageError = com.jstudy.inout.common.exception.ErrorCode.INVALID_ORDER_STATUS;
        var lotError = com.jstudy.inout.common.exception.ErrorCode.HQ_PURCHASE_INVALID;

        // 생산 대기: 배송 없음, 입고·출고 거절. 품목 처리 API로 같은 상태를 다시 보내도 배송이 생기지 않는다
        assertThat(orderAdmService.getOrderDetail(id).getProductionStage()).isEqualTo(WAITING);
        assertThat(onOrderOf(beans)).isEqualTo(30 + 10);   // 아직 만들기 전이어도 주문 중 수량에는 들어간다
        assertThatThrownBy(() -> hqInboundService.receive(id, admin.getId())).extracting("code").isEqualTo(stageError);
        assertThatThrownBy(() -> hqProductionService.ship(id, admin.getId(), ship(line[0], "L1", null))).extracting("code").isEqualTo(stageError);
        tx.executeWithoutResult(st -> deliveryService.startHqInbound(orderRepository.findById(id).orElseThrow()));
        assertThat(deliveryRepository.findByOrderRequest_Id(id)).isEmpty();

        // 생산 중: 두 번 시작 거절, 로트가 틀리면 출고 거절하고 단계·배송 그대로
        hqProductionService.start(id, admin.getId());
        assertThatThrownBy(() -> hqProductionService.start(id, admin.getId())).extracting("code").isEqualTo(stageError);
        assertThatThrownBy(() -> hqProductionService.ship(id, admin.getId(), ship(line[0], " ", null))).extracting("code").isEqualTo(lotError);
        assertThatThrownBy(() -> hqProductionService.ship(id, admin.getId(), ship(line[0], "L1", java.time.LocalDate.now().minusDays(1))))
                .extracting("code").isEqualTo(lotError);
        assertThatThrownBy(() -> hqProductionService.ship(id, admin.getId(), ship(beansLine, "L1", null))).extracting("code").isEqualTo(lotError);
        assertThat(orderAdmService.getOrderDetail(id).getProductionStage()).isEqualTo(IN_PROGRESS);
        assertThat(deliveryRepository.findByOrderRequest_Id(id)).isEmpty();

        // 공장 출고: 이때 배송이 시작되고, 두 번 출고는 거절
        java.time.LocalDate exp = java.time.LocalDate.now().plusMonths(3);
        hqProductionService.ship(id, admin.getId(), ship(line[0], " LOT-7 ", exp));
        assertThat(orderAdmService.getOrderDetail(id).getProductionStage()).isEqualTo(SHIPPED);
        assertThat(deliveryRepository.findByOrderRequest_Id(id).orElseThrow().getStatus()).isEqualTo(DeliveryStatus.SHIPPING);
        assertThatThrownBy(() -> hqProductionService.ship(id, admin.getId(), ship(line[0], "L2", null))).extracting("code").isEqualTo(stageError);

        // 로트를 따로 안 보내도 ([배송 관리]의 [완료]) 출고 때 로트로 입고된다
        hqInboundService.receive(id, admin.getId());
        var history = receivingRepository.findAllByItem_ItemId(beans.getItemId());
        assertThat(history).anySatisfy(h -> {
            assertThat(h.getLotNo()).isEqualTo("LOT-7");
            assertThat(h.getExpiryDate()).isEqualTo(exp);
        });
        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5 + 10);
    }

    @Test
    @DisplayName("서버를 다시 켜도 입고 완료한 본사 발주는 입고 완료로 남고(취소한 남은 수량도 주문 중에 안 들어감), 이미 입고 대기로 돌아간 것은 되살린다. 입고 대기 중인 것은 그대로")
    void restart_keepsInboundCompleted() {
        java.util.function.Supplier<Long> create = () -> {
            Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                    List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), null, 10)), null)).orderIds().get(0);
            extraOrderIds.add(id);
            return id;
        };
        int before = onOrderOf(milk);
        Long closed = create.get();
        Long[] line = new Long[1];
        tx.executeWithoutResult(st -> line[0] = orderRepository.findById(closed).orElseThrow().getOrderDetails().get(0).getOrderDetailId());
        hqSupplierReplyService.accept(closed, admin.getId());
        hqInboundService.receive(closed, admin.getId(), java.util.Map.of(line[0], 4), true);   // 4개만 받고 6개는 취소
        Long waiting = create.get();

        orderStatusRenameRunner.run(null);
        assertThat(orderRepository.findById(closed).orElseThrow().getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(orderRepository.findById(waiting).orElseThrow().getStatus()).isEqualTo(OrderStatus.APPROVED);
        assertThat(onOrderOf(milk)).isEqualTo(before + 10);   // 기다리는 10개만

        tx.executeWithoutResult(st -> orderRepository.findById(closed).orElseThrow().updateStatus(OrderStatus.APPROVED));   // 예전 버그로 돌아간 상태
        orderStatusRenameRunner.run(null);
        assertThat(orderRepository.findById(closed).orElseThrow().getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(orderRepository.findById(waiting).orElseThrow().getStatus()).isEqualTo(OrderStatus.APPROVED);
    }

    private static com.jstudy.inout.stock.dto.admin.FactoryDtos.ItemsRequest items(Boolean allowMove, Long... ids) {
        return new com.jstudy.inout.stock.dto.admin.FactoryDtos.ItemsRequest(List.of(ids), allowMove);
    }

    @Test
    @DisplayName("공장 화면: 여러 상품을 한 번에 연결하고, 다른 공장 상품은 확인했을 때만 옮기며, 하나라도 안 되면 아무것도 바꾸지 않는다. 연결 해제는 자기 공장 상품만")
    void factoryItems_connectMoveDisconnect() {
        com.jstudy.inout.stock.entity.Vendor[] f = new com.jstudy.inout.stock.entity.Vendor[2];
        tx.executeWithoutResult(st -> {
            f[0] = factory("인천", 3);
            f[1] = factory("부산", 4);
        });
        Long a = f[0].getId();
        Long b = f[1].getId();
        java.util.function.Function<Long, List<Long>> itemIds = id -> factoryAdmService.overview().items().stream()
                .filter(i -> i.factoryId().equals(id)).map(com.jstudy.inout.stock.dto.admin.FactoryDtos.ProductionItem::itemId).toList();

        factoryAdmService.connectItems(a, items(null, beans.getItemId()));
        assertThat(itemIds.apply(a)).containsExactly(beans.getItemId());
        // 원두: 재고 5 + 들어올 것 30 > 안전재고 → 부족 아님
        assertThat(productionItem(beans)).satisfies(i -> {
            assertThat(i.onOrder()).isEqualTo(30);
            assertThat(i.low()).isFalse();
        });
        assertThat(factoryAdmService.candidates(b)).anySatisfy(c -> {
            assertThat(c.itemId()).isEqualTo(beans.getItemId());
            assertThat(c.factoryId()).isEqualTo(a);
        });

        // 원두는 인천 공장 것 → 확인 없이 부산으로 옮기면 거절, 같이 고른 우유도 연결되지 않는다
        assertThatThrownBy(() -> factoryAdmService.connectItems(b, items(null, milk.getItemId(), beans.getItemId())))
                .extracting("code").isEqualTo(com.jstudy.inout.common.exception.ErrorCode.VENDOR_INVALID);
        assertThat(itemIds.apply(b)).isEmpty();

        factoryAdmService.connectItems(b, items(true, milk.getItemId(), beans.getItemId()));
        assertThat(itemIds.apply(b)).containsExactlyInAnyOrder(milk.getItemId(), beans.getItemId());
        assertThat(itemIds.apply(a)).isEmpty();

        // 인천 화면이 낡아 원두를 풀려고 해도 부산 연결은 그대로
        factoryAdmService.disconnectItems(a, items(null, beans.getItemId()));
        assertThat(itemIds.apply(b)).contains(beans.getItemId());
        factoryAdmService.disconnectItems(b, items(null, beans.getItemId()));
        assertThat(itemIds.apply(b)).containsExactly(milk.getItemId());
        assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getCurrentStock()).isEqualTo(5);
    }

    private com.jstudy.inout.stock.dto.admin.FactoryDtos.ProductionItem productionItem(Item item) {
        return factoryAdmService.overview().items().stream().filter(i -> i.itemId().equals(item.getItemId())).findFirst().orElseThrow();
    }

    private java.util.Optional<com.jstudy.inout.stock.dto.admin.FactoryDtos.OpenRequest> openRequest(Long orderId) {
        return factoryAdmService.overview().requests().stream().filter(r -> r.orderId().equals(orderId)).findFirst();
    }

    @Test
    @DisplayName("공장 화면: 재고에 들어올 수량을 더해도 안전재고 이하(같은 값 포함)인 상품만 부족으로 보고, 생산 요청을 내면 빠진다")
    void factoryLowItems_countOnOrder() {
        com.jstudy.inout.stock.entity.Vendor[] v = new com.jstudy.inout.stock.entity.Vendor[1];
        tx.executeWithoutResult(st -> v[0] = factory("부족", 3));
        Long id = v[0].getId();
        factoryAdmService.connectItems(id, items(null, milk.getItemId()));
        int onOrder = onOrderOf(milk);
        // 안전재고 = 지금 재고 + 들어올 것 → 딱 같아도 부족
        stockAdmService.updateStock(milk.getItemId(), com.jstudy.inout.stock.dto.admin.StockUpdate.builder().name(milk.getName())
                .categoryId(category.getCategoryId()).unitPrice(1_000L).minStockLevel(8 + onOrder).build(), admin.getId());
        assertThat(productionItem(milk).low()).isTrue();

        extraOrderIds.addAll(hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), id, 1)), null)).orderIds());
        assertThat(productionItem(milk).low()).isFalse();
    }

    @Test
    @DisplayName("공장 화면: 할 일은 예정일이 이른 순이고 지난 날수가 음수로 나오며, 나눠 받으면 남은 수량, 다 받으면 빠진다. 공장 정보 수정은 같은 이름·협력사를 거절한다")
    void factoryTodo_andUpdate() {
        com.jstudy.inout.stock.entity.Vendor[] v = new com.jstudy.inout.stock.entity.Vendor[3];
        tx.executeWithoutResult(st -> {
            v[0] = factory("할일", 3);
            v[1] = factory("다른공장", 4);
            v[2] = vendor("협력", 5);
        });
        Long id = v[0].getId();
        factoryAdmService.connectItems(id, items(null, beans.getItemId()));
        java.util.function.Supplier<Long> create = () -> {
            Long order = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                    List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), id, 7)), null)).orderIds().get(0);
            extraOrderIds.add(order);
            return order;
        };
        Long onTime = create.get();
        Long late = create.get();
        tx.executeWithoutResult(st -> orderRepository.findById(late).orElseThrow().updateProcessDate(java.time.LocalDateTime.now().minusDays(5)));

        assertThat(openRequest(onTime)).hasValueSatisfying(r -> {
            assertThat(r.factoryId()).isEqualTo(id);
            assertThat(r.daysLeft()).isEqualTo(3);
            assertThat(r.lines()).singleElement().satisfies(l -> assertThat(l.remaining()).isEqualTo(7));
        });
        assertThat(openRequest(late)).hasValueSatisfying(r -> assertThat(r.daysLeft()).isEqualTo(-2));   // 5일 전 요청 + 생산 3일
        assertThat(factoryAdmService.overview().requests()).extracting(r -> r.orderId()).containsSubsequence(late, onTime);

        hqProductionService.start(late, admin.getId());
        Long line = openRequest(late).orElseThrow().lines().get(0).orderDetailId();
        hqProductionService.ship(late, admin.getId(), ship(line, "L1", null));
        hqInboundService.receive(late, admin.getId(), java.util.Map.of(line, 5), false);
        assertThat(openRequest(late)).hasValueSatisfying(r -> assertThat(r.lines().get(0).remaining()).isEqualTo(2));
        hqInboundService.receive(late, admin.getId());
        assertThat(openRequest(late)).isEmpty();

        assertThatThrownBy(() -> factoryAdmService.update(id, new com.jstudy.inout.stock.dto.admin.FactoryDtos.UpdateRequest(v[1].getName(), null, 3)))
                .extracting("code").isEqualTo(com.jstudy.inout.common.exception.ErrorCode.VENDOR_DUPLICATE);
        assertThatThrownBy(() -> factoryAdmService.candidates(v[2].getId()))
                .extracting("code").isEqualTo(com.jstudy.inout.common.exception.ErrorCode.VENDOR_NOT_FOUND);
        factoryAdmService.update(id, new com.jstudy.inout.stock.dto.admin.FactoryDtos.UpdateRequest(v[0].getName(), " 032-1 ", 6));
        assertThat(factoryAdmService.overview().factories()).filteredOn(f -> f.vendorId().equals(id)).singleElement().satisfies(f -> {
            assertThat(f.leadTimeDays()).isEqualTo(6);
            assertThat(f.phone()).isEqualTo("032-1");
        });
        assertThat(factoryAdmService.overview().factories()).noneMatch(f -> f.vendorId().equals(v[2].getId()));   // 협력사는 공장 목록에 없다
    }

    @Test
    @DisplayName("생산 중단: 기본 공급처가 주 협력사로 바뀌고 그 공장에는 새 요청·생산 시작이 막히며, 재개하면 다시 공장이 기본이 된다")
    void factoryPause_fallsBackToVendor() {
        com.jstudy.inout.stock.entity.Vendor[] v = new com.jstudy.inout.stock.entity.Vendor[2];
        tx.executeWithoutResult(st -> {
            v[0] = factory("중단", 3);
            v[1] = vendor("급한협력사", 2);
            itemRepository.findById(beans.getItemId()).orElseThrow().assignVendor(v[1]);
        });
        Long id = v[0].getId();
        factoryAdmService.connectItems(id, items(null, beans.getItemId()));
        java.util.function.Supplier<List<Long>> order = () -> tx.execute(st -> HqPurchaseService.vendorOptions(
                itemRepository.findById(beans.getItemId()).orElseThrow(), new com.jstudy.inout.stock.service.ItemCostService.Costs(java.util.Map.of()))
                .stream().map(o -> o.vendorId()).toList());
        java.util.function.Supplier<Integer> leadTime = () -> tx.execute(st -> itemRepository.findById(beans.getItemId()).orElseThrow().leadTimeDays());
        var make = new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), id, 5)), null);

        assertThat(order.get()).containsExactly(id, v[1].getId());
        assertThat(leadTime.get()).isEqualTo(3);
        Long before = hqPurchaseService.createManual(admin.getId(), make).orderIds().get(0);
        extraOrderIds.add(before);

        assertThatThrownBy(() -> factoryAdmService.pause(id, new com.jstudy.inout.stock.dto.admin.FactoryDtos.PauseRequest("점검", java.time.LocalDate.now().minusDays(1))))
                .extracting("code").isEqualTo(com.jstudy.inout.common.exception.ErrorCode.VENDOR_INVALID);
        factoryAdmService.pause(id, new com.jstudy.inout.stock.dto.admin.FactoryDtos.PauseRequest(" 설비 점검 ", java.time.LocalDate.now().plusDays(2)));
        assertThat(factoryAdmService.overview().factories()).filteredOn(f -> f.vendorId().equals(id)).singleElement().satisfies(f -> {
            assertThat(f.paused()).isTrue();
            assertThat(f.pauseReason()).isEqualTo("설비 점검");
        });
        // 상품 상세의 공급처 목록도 중단을 알아야 기본 공급처를 맞게 보여 준다
        assertThat(vendorAdmService.list()).filteredOn(m -> id.equals(m.get("vendorId"))).singleElement().satisfies(m -> assertThat(m.get("paused")).isEqualTo(true));
        assertThat(order.get()).containsExactly(v[1].getId(), id);
        assertThat(leadTime.get()).isEqualTo(2);
        assertThatThrownBy(() -> hqPurchaseService.createManual(admin.getId(), make)).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.HQ_PURCHASE_INVALID);
        assertThatThrownBy(() -> hqProductionService.start(before, admin.getId())).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.HQ_PURCHASE_INVALID);

        factoryAdmService.resume(id);
        assertThat(order.get()).containsExactly(id, v[1].getId());
        hqProductionService.start(before, admin.getId());
        assertThat(orderAdmService.getOrderDetail(before).getProductionStage()).isEqualTo(com.jstudy.inout.order.entity.ProductionStage.IN_PROGRESS);
        tx.executeWithoutResult(st -> itemRepository.findById(beans.getItemId()).orElseThrow().assignVendor(null));
    }

    @Test
    @DisplayName("생산 불가: 생산 대기·생산 중인 요청만 이유를 남기고 닫히고 주문 중 수량과 할 일에서 빠진다. 출고한 요청과 협력사 구매는 거절")
    void productionCancel_onlyBeforeShip() {
        com.jstudy.inout.stock.entity.Vendor[] v = new com.jstudy.inout.stock.entity.Vendor[1];
        tx.executeWithoutResult(st -> v[0] = factory("불가", 3));
        factoryAdmService.connectItems(v[0].getId(), items(null, beans.getItemId()));
        java.util.function.Supplier<Long> create = () -> {
            Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                    List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), v[0].getId(), 9)), null)).orderIds().get(0);
            extraOrderIds.add(id);
            return id;
        };
        var stageError = com.jstudy.inout.common.exception.ErrorCode.INVALID_ORDER_STATUS;
        int before = onOrderOf(beans);

        Long waiting = create.get();
        Long making = create.get();
        hqProductionService.start(making, admin.getId());
        assertThat(onOrderOf(beans)).isEqualTo(before + 18);
        hqProductionService.cancel(waiting, admin.getId(), " 재료 부족 ");
        hqProductionService.cancel(making, admin.getId(), "설비 고장");
        assertThat(onOrderOf(beans)).isEqualTo(before);
        assertThat(openRequest(waiting)).isEmpty();
        OrderRequest closed = orderRepository.findById(waiting).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(closed.getRejectReason()).isEqualTo("생산 불가: 재료 부족");
        assertThat(deliveryRepository.findByOrderRequest_Id(waiting)).isEmpty();
        assertThatThrownBy(() -> hqProductionService.cancel(waiting, admin.getId(), "또")).extracting("code").isEqualTo(stageError);

        Long shipped = create.get();
        hqProductionService.start(shipped, admin.getId());
        hqProductionService.ship(shipped, admin.getId(), ship(openRequest(shipped).orElseThrow().lines().get(0).orderDetailId(), "L1", null));
        assertThatThrownBy(() -> hqProductionService.cancel(shipped, admin.getId(), "늦음")).extracting("code").isEqualTo(stageError);
        assertThat(openRequest(shipped)).isPresent();

        Long purchase = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), null, 2)), null)).orderIds().get(0);
        extraOrderIds.add(purchase);
        assertThatThrownBy(() -> hqProductionService.cancel(purchase, admin.getId(), "x")).extracting("code").isEqualTo(stageError);
    }

    @Test
    @DisplayName("생산 단계: 협력사 구매 발주에는 생산 시작을 할 수 없다")
    void productionStages_rejectPurchase() {
        Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), null, 2)), null)).orderIds().get(0);
        extraOrderIds.add(id);
        assertThat(orderAdmService.getOrderDetail(id).getProductionStage()).isNull();
        assertThatThrownBy(() -> hqProductionService.start(id, admin.getId())).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.INVALID_ORDER_STATUS);
    }

    @Test
    @DisplayName("생산 공장 자리: 협력사 자리에 공장, 공장 자리에 협력사를 고르면 거절되고 상품은 그대로다")
    void itemVendorSlots_rejectWrongType() {
        com.jstudy.inout.stock.entity.Vendor[] v = new com.jstudy.inout.stock.entity.Vendor[2];
        tx.executeWithoutResult(st -> {
            v[0] = factory("공장", 3);
            v[1] = vendor("협력", 5);
        });
        java.util.function.Function<com.jstudy.inout.stock.dto.admin.StockUpdate.StockUpdateBuilder, com.jstudy.inout.stock.dto.admin.StockUpdate> base =
                b -> b.name(beans.getName()).categoryId(category.getCategoryId()).unitPrice(1_000L).minStockLevel(10).build();

        assertThatThrownBy(() -> stockAdmService.updateStock(beans.getItemId(),
                base.apply(com.jstudy.inout.stock.dto.admin.StockUpdate.builder().vendorId(v[0].getId())), admin.getId()))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.VENDOR_INVALID);
        assertThatThrownBy(() -> stockAdmService.updateStock(beans.getItemId(),
                base.apply(com.jstudy.inout.stock.dto.admin.StockUpdate.builder().factoryId(v[1].getId())), admin.getId()))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.VENDOR_INVALID);
        assertThatThrownBy(() -> stockAdmService.updateStock(beans.getItemId(),
                base.apply(com.jstudy.inout.stock.dto.admin.StockUpdate.builder().backupVendorIds(List.of(v[0].getId()))), admin.getId()))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.VENDOR_INVALID);

        tx.executeWithoutResult(st -> {
            Item b = itemRepository.findById(beans.getItemId()).orElseThrow();
            assertThat(b.getVendor()).isNull();
            assertThat(b.getFactory()).isNull();
            assertThat(b.getBackupVendors()).isEmpty();
        });

        // 맞게 고르면 저장되고, 0을 보내면 생산 공장이 없어진다
        stockAdmService.updateStock(beans.getItemId(),
                base.apply(com.jstudy.inout.stock.dto.admin.StockUpdate.builder().factoryId(v[0].getId())), admin.getId());
        tx.executeWithoutResult(st -> assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getFactory().getId()).isEqualTo(v[0].getId()));
        stockAdmService.updateStock(beans.getItemId(),
                base.apply(com.jstudy.inout.stock.dto.admin.StockUpdate.builder().factoryId(0L)), admin.getId());
        tx.executeWithoutResult(st -> assertThat(itemRepository.findById(beans.getItemId()).orElseThrow().getFactory()).isNull());
    }

    private int onOrderOf(Item item) {
        return detailRepository.sumOnOrderHqPurchaseByItem().stream()
                .filter(r -> ((Number) r[0]).longValue() == item.getItemId())
                .mapToInt(r -> ((Number) r[1]).intValue()).sum();
    }

    // ── 주 협력사 + 대체 협력사 ─────────────────────────────────────

    private com.jstudy.inout.stock.entity.Vendor vendor(String name, int leadDays) {
        com.jstudy.inout.stock.entity.Vendor v = vendorRepository.save(com.jstudy.inout.stock.entity.Vendor.builder()
                .name(name + "-" + UUID.randomUUID().toString().substring(0, 6)).phone("02-1111-2222").leadTimeDays(leadDays).build());
        vendorIds.add(v.getId());
        return v;
    }

    @Test
    @DisplayName("대체 협력사: 상품마다 주·대체 협력사 중에서 골라 쓰면 협력사별로 입고 요청이 나뉘고, 각 요청은 고른 협력사로 나간다")
    void manualRequest_backupVendor_splitsByVendor() {
        com.jstudy.inout.stock.entity.Vendor[] v = new com.jstudy.inout.stock.entity.Vendor[2];
        tx.executeWithoutResult(st -> {
            v[0] = vendor("주거래", 7);
            v[1] = vendor("빠른대체", 2);
            Item b = itemRepository.findById(beans.getItemId()).orElseThrow();
            b.assignVendor(v[0]);
            b.replaceBackupVendors(List.of(v[1]));
        });

        List<Long> ids = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(
                        new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), v[1].getId(), 10),   // 원두는 빠른 대체 협력사에서
                        new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(milk.getItemId(), null, 4)),            // 우유는 주(기본) 협력사
                null)).orderIds();
        extraOrderIds.addAll(ids);

        assertThat(ids).hasSize(2);
        tx.executeWithoutResult(st -> {
            java.util.Map<String, Long> totalByVendor = new java.util.HashMap<>();
            for (Long id : ids) {
                OrderRequest o = orderRepository.findById(id).orElseThrow();
                totalByVendor.put(o.vendorName(), o.getTotalPrice());
            }
            assertThat(totalByVendor).containsEntry(v[1].getName(), 10 * 1_000L)
                    .containsEntry(com.jstudy.inout.stock.entity.Vendor.DEFAULT_NAME, 4 * 1_000L);
        });
    }

    @Test
    @DisplayName("대체 협력사: 그 상품을 팔지 않는 협력사를 고르면 거절되고 아무것도 만들어지지 않는다")
    void manualRequest_unlinkedVendor_rejected() {
        com.jstudy.inout.stock.entity.Vendor[] other = new com.jstudy.inout.stock.entity.Vendor[1];
        tx.executeWithoutResult(st -> other[0] = vendor("상관없는곳", 3));
        long before = orderRepository.count();

        assertThatThrownBy(() -> hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(
                List.of(new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), other[0].getId(), 10)), null)))
                .isInstanceOf(InoutException.class).extracting("code")
                .isEqualTo(com.jstudy.inout.common.exception.ErrorCode.HQ_PURCHASE_INVALID);
        assertThat(orderRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("대체 협력사 목록: 주 협력사는 대체 목록에 넣지 않고, 대체였던 곳을 주 협력사로 바꾸면 대체 목록에서 빠진다. 입고 요청 목록에는 주 협력사 먼저, 대체는 빠른 순")
    void backupVendors_keepPrimaryOut_andOrder() {
        tx.executeWithoutResult(st -> {
            com.jstudy.inout.stock.entity.Vendor main = vendor("주", 7);
            com.jstudy.inout.stock.entity.Vendor slow = vendor("느린대체", 5);
            com.jstudy.inout.stock.entity.Vendor fast = vendor("빠른대체", 1);
            Item b = itemRepository.findById(beans.getItemId()).orElseThrow();
            b.assignVendor(main);
            b.replaceBackupVendors(List.of(main, slow, fast));
            assertThat(b.getBackupVendors()).extracting(com.jstudy.inout.stock.entity.Vendor::getId)
                    .containsExactlyInAnyOrder(slow.getId(), fast.getId());

            var options = HqPurchaseService.vendorOptions(b, new com.jstudy.inout.stock.service.ItemCostService.Costs(java.util.Map.of()));
            assertThat(options).extracting(o -> o.vendorId()).containsExactly(main.getId(), fast.getId(), slow.getId());
            assertThat(options.get(0).primary()).isTrue();

            b.assignVendor(fast);
            assertThat(b.getBackupVendors()).extracting(com.jstudy.inout.stock.entity.Vendor::getId)
                    .containsExactly(slow.getId());
            assertThat(b.canBuyFrom(fast.getId())).isTrue();
            assertThat(b.canBuyFrom(slow.getId())).isTrue();
            assertThat(b.canBuyFrom(main.getId())).isFalse();   // 이제 주도 대체도 아님
            b.replaceBackupVendors(List.of());   // 정리 (vendor 삭제 전에 연결을 끊는다)
            b.assignVendor(null);
        });
    }

    private static com.jstudy.inout.stock.dto.admin.ItemCostDtos.SaveRequest costs(Long stockCost, Object... vendorAndCost) {
        List<com.jstudy.inout.stock.dto.admin.ItemCostDtos.SaveRequest.Cost> lines = new java.util.ArrayList<>();
        for (int i = 0; i < vendorAndCost.length; i += 2) {
            lines.add(new com.jstudy.inout.stock.dto.admin.ItemCostDtos.SaveRequest.Cost((Long) vendorAndCost[i], (Long) vendorAndCost[i + 1]));
        }
        return new com.jstudy.inout.stock.dto.admin.ItemCostDtos.SaveRequest(stockCost, lines);
    }

    @Test
    @DisplayName("원가: 요청할 때 고른 공급처의 원가를 남기고, 나중에 원가가 올라도 그 요청은 그대로이며, 받을 때 재고 평균 원가를 다시 낸다")
    void purchaseKeepsCostAndReceivingAverages() {
        Long[] v = new Long[2];
        tx.executeWithoutResult(st -> {
            com.jstudy.inout.stock.entity.Vendor main = vendor("주", 2);
            com.jstudy.inout.stock.entity.Vendor backup = vendor("대체", 1);
            Item b = itemRepository.findById(beans.getItemId()).orElseThrow();
            b.assignVendor(main);
            b.replaceBackupVendors(List.of(backup));
            v[0] = main.getId();
            v[1] = backup.getId();
        });
        // 재고 5개. 처음 적는 원가라 평균은 기본 공급처의 값(600원)으로 시작한다
        assertThat(itemCostService.save(beans.getItemId(), costs(null, v[0], 600L, v[1], 900L), admin.getId()).stockCost()).isEqualTo(600L);

        Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(List.of(
                new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), v[1], 10)), null)).orderIds().get(0);
        extraOrderIds.add(id);
        assertThat(orderAdmService.getOrderDetail(id).getTotalPrice()).as("매장에 파는 값(1,000원)이 아니라 사 오는 값").isEqualTo(9_000L);

        itemCostService.save(beans.getItemId(), costs(null, v[1], 2_000L), admin.getId());   // 요청한 뒤에 올랐다
        hqSupplierReplyService.accept(id, admin.getId());
        hqInboundService.receive(id, admin.getId());

        tx.executeWithoutResult(st -> {
            Item b = itemRepository.findById(beans.getItemId()).orElseThrow();
            assertThat(b.getCurrentStock()).isEqualTo(15);
            assertThat(b.getAverageCost()).isEqualByComparingTo("800");   // (5×600 + 10×900) ÷ 15
            assertThat(receivingRepository.findAllByItem_ItemId(b.getItemId())).extracting(StockReceivingHistory::getUnitCost).containsExactly(900L);
            b.replaceBackupVendors(List.of());
            b.assignVendor(null);
        });
    }

    @Test
    @DisplayName("원가를 적지 않은 상품: 입고 요청 금액은 0원이 아니라 비어 있고, 그 상품을 팔지 않는 공급처의 원가는 저장하지 않는다")
    void unknownCostStaysEmpty() {
        Long[] v = new Long[2];
        tx.executeWithoutResult(st -> {
            com.jstudy.inout.stock.entity.Vendor main = vendor("주", 2);
            v[0] = main.getId();
            v[1] = vendor("상관없는곳", 2).getId();
            itemRepository.findById(beans.getItemId()).orElseThrow().assignVendor(main);
        });
        Long id = hqPurchaseService.createManual(admin.getId(), new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest(List.of(
                new com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest.Line(beans.getItemId(), null, 10)), null)).orderIds().get(0);
        extraOrderIds.add(id);

        var detail = orderAdmService.getOrderDetail(id);
        assertThat(detail.getTotalPrice()).isNull();
        assertThat(detail.getUnknownCostCount()).isEqualTo(1);
        assertThat(detail.getItems().get(0).getSubTotal()).isNull();
        assertThatThrownBy(() -> itemCostService.save(beans.getItemId(), costs(null, v[0], 500L, v[1], 500L), admin.getId()))
                .isInstanceOf(InoutException.class);
        assertThat(itemSupplyCostRepository.findByItemIds(List.of(beans.getItemId()))).as("하나라도 틀리면 아무것도 저장하지 않는다").isEmpty();
        tx.executeWithoutResult(st -> itemRepository.findById(beans.getItemId()).orElseThrow().assignVendor(null));
    }
}
