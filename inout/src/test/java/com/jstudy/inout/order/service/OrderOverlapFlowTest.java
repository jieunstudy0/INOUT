package com.jstudy.inout.order.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.dto.CartAddRequest;
import com.jstudy.inout.order.dto.CartResponse;
import com.jstudy.inout.order.dto.OrderCreateRequest;
import com.jstudy.inout.order.dto.OrderOverlap;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.CartDetailRepository;
import com.jstudy.inout.order.repository.CartRepository;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 같은 매장 직원 두 명이 같은 상품을 따로 기안할 때.
 * (문제: 서로 모른 채 기안하면 점주에게 두 건이 가고, 둘 다 결제하면 두 배로 주문됐다)
 */
@SpringBootTest
@ActiveProfiles("test")
class OrderOverlapFlowTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private OrderEmpService orderEmpService;
    @Autowired private CartEmpService cartEmpService;
    @Autowired private CartRepository cartRepository;
    @Autowired private CartDetailRepository cartDetailRepository;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private StoreStockRepository storeStockRepository;
    @Autowired private StoreStockHistoryRepository historyRepository;
    @Autowired private StockCountSheetRepository sheetRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private DeliveryRepository deliveryRepository;

    private StoreStockFixture f;
    private User kim;
    private User lee;
    private User park;
    private User otherStore;
    private Item beans;
    private Item cups;
    private Item milk;

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        Store store = f.store("겹침매장");
        kim = f.user(store, "김직원");
        lee = f.user(store, "이직원");
        park = f.user(store, "박직원");
        otherStore = f.user(f.store("다른매장"), "최직원");
        beans = f.item("원두", 1000);
        cups = f.item("컵", 1000);
        milk = f.item("우유", 1000);
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> {
            for (User user : List.of(kim, lee, park, otherStore)) {
                cartRepository.findByUser_Id(user.getId()).ifPresent(cart -> {
                    cartDetailRepository.deleteAll(cartDetailRepository.findAllByCart_User_Id(user.getId()));
                    cartRepository.delete(cart);
                });
                orderRepository.findAllByRequestUser_IdOrderByRequestDateDesc(user.getId()).stream()
                        .filter(o -> deliveryRepository.findByOrderRequest_Id(o.getId()).isEmpty())
                        .forEach(orderRepository::delete);
            }
        });
        f.cleanUp();
    }

    @Test
    @DisplayName("다른 직원이 같은 상품을 이미 기안했으면, 누가 몇 개를 보냈는지 미리 알려 준다")
    void preview_showsWhoSentWhat() {
        add(kim, beans, 5);
        add(kim, cups, 2);
        Long kimOrder = submit(kim);

        add(lee, beans, 3);
        add(lee, milk, 1);

        List<OrderOverlap> overlaps = preview(lee);
        assertThat(overlaps).extracting(OrderOverlap::orderId, OrderOverlap::requesterName, OrderOverlap::byOwner, OrderOverlap::sameOrder)
                .containsExactly(tuple(kimOrder, "김직원", false, false));
        assertThat(overlaps.get(0).lines()).extracting(OrderOverlap.Line::itemId, OrderOverlap.Line::sentQuantity, OrderOverlap.Line::myQuantity)
                .containsExactly(tuple(beans.getItemId(), 5, 3));   // 겹치는 상품만
    }

    @Test
    @DisplayName("상품과 수량이 모두 같을 때만 똑같은 발주로 표시한다")
    void preview_sameOrder() {
        add(kim, beans, 5);
        add(kim, cups, 2);
        submit(kim);

        add(lee, cups, 2);
        add(lee, beans, 5);
        assertThat(preview(lee)).extracting(OrderOverlap::sameOrder).containsExactly(true);

        add(lee, beans, 1);
        assertThat(preview(lee)).extracting(OrderOverlap::sameOrder).containsExactly(false);
    }

    @Test
    @DisplayName("겹침을 확인하지 않고 신청하면 접수하지 않고 장바구니도 그대로 둔다. 확인한 발주를 적으면 접수한다")
    void submit_requiresConfirmation() {
        add(kim, beans, 5);
        Long kimOrder = submit(kim);
        add(lee, beans, 5);

        assertThatThrownBy(() -> submit(lee)).isInstanceOf(InoutException.class)
                .hasMessageContaining("김직원 직원이").hasMessageContaining("#" + kimOrder)
                .extracting("code").isEqualTo(ErrorCode.DUPLICATE_ORDER_DRAFT);
        assertThat(ordersOf(lee)).isEmpty();
        assertThat(cartIds(lee)).hasSize(1);

        submit(lee, kimOrder);
        assertThat(ordersOf(lee)).hasSize(1);
    }

    @Test
    @DisplayName("안내를 본 뒤 또 다른 직원이 기안했으면 다시 알린다 (본 적 없는 발주는 확인한 것이 아니다)")
    void submit_newOverlapAfterConfirmation() {
        add(kim, beans, 5);
        Long kimOrder = submit(kim);
        add(park, beans, 1);
        add(lee, beans, 5);
        submit(park, kimOrder);

        assertThatThrownBy(() -> submit(lee, kimOrder)).extracting("code").isEqualTo(ErrorCode.DUPLICATE_ORDER_DRAFT);
        assertThat(ordersOf(lee)).isEmpty();
    }

    @Test
    @DisplayName("본사가 승인해 오고 있는 발주도 겹친다고 알린다")
    void shippedButNotReceived_overlaps() {
        OrderRequest shipped = f.shippedOrder(kim, DeliveryStatus.SHIPPING, List.of(beans), List.of(5));
        add(lee, beans, 5);

        assertThat(preview(lee)).extracting(OrderOverlap::orderId).containsExactly(shipped.getId());
    }

    @Test
    @DisplayName("끝났거나 상관없는 발주는 알리지 않는다: 이미 받음·받을 기간 지남·취소·본사가 반려한 품목·내 발주·다른 매장·다른 상품")
    void unrelatedOrders_noOverlap() {
        f.receivedOrder(kim, List.of(beans), List.of(5));
        OrderRequest old = f.shippedOrder(kim, DeliveryStatus.COMPLETED, List.of(beans), List.of(5));
        f.tx.executeWithoutResult(t -> deliveryRepository.findByOrderRequest_Id(old.getId()).orElseThrow()
                .completeDelivery(LocalDateTime.now().minusDays(15)));
        OrderRequest rejectedLine = f.shippedOrder(kim, DeliveryStatus.SHIPPING, List.of(beans, cups), List.of(5, 1));
        f.tx.executeWithoutResult(t -> orderDetailRepository.findAll().stream()
                .filter(d -> d.getOrderRequest().getId().equals(rejectedLine.getId()) && d.getItem().getItemId().equals(beans.getItemId()))
                .forEach(d -> ReflectionTestUtils.setField(d, "status", OrderDetailStatus.REJECTED)));
        add(kim, beans, 5);
        orderEmpService.cancelOrder(kim.getId(), submit(kim));
        f.shippedOrder(lee, DeliveryStatus.SHIPPING, List.of(beans), List.of(5));
        add(otherStore, beans, 5);
        submit(otherStore);
        add(kim, milk, 5);
        submit(kim);

        add(lee, beans, 5);

        assertThat(preview(lee)).isEmpty();
        assertThat(submit(lee)).isNotNull();
    }

    @Test
    @DisplayName("두 직원이 같은 상품을 담은 순서만 다르게 동시에 신청하면 한 건만 접수되고, 나머지는 겹침 안내를 받는다")
    void concurrentSubmit_onlyOneAccepted() throws Exception {
        for (int round = 0; round < 10; round++) {
            add(kim, beans, 5);
            add(kim, cups, 2);
            add(lee, cups, 2);
            add(lee, beans, 5);

            List<Object> results = together(() -> submit(kim), () -> submit(lee));

            assertThat(results).filteredOn(r -> r instanceof Long).hasSize(1);
            assertThat(results).filteredOn(r -> r instanceof InoutException e && e.getCode() == ErrorCode.DUPLICATE_ORDER_DRAFT).hasSize(1);
            // 다음 판을 위해 접수된 기안을 취소하고 장바구니를 비운다
            for (User user : List.of(kim, lee)) {
                ordersOf(user).stream().filter(o -> o.getStatus() == OrderStatus.REQUESTED)
                        .forEach(o -> orderEmpService.cancelOrder(user.getId(), o.getId()));
                cartEmpService.deleteAllCartItems(user.getId());
            }
        }
    }

    private List<Object> together(java.util.concurrent.Callable<Long> a, java.util.concurrent.Callable<Long> b) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (var task : List.of(a, b)) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return task.call();
                    } catch (Exception e) {
                        return e;
                    }
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private void add(User user, Item item, int qty) {
        cartEmpService.addToCart(user.getId(), new CartAddRequest(item.getItemId(), qty));
    }

    private List<Long> cartIds(User user) {
        return cartEmpService.getCartList(user.getId()).getItems().stream().map(CartResponse.CartItemResponse::getCartId).toList();
    }

    private List<OrderOverlap> preview(User user) {
        return orderEmpService.getOrderPreview(user.getId(), OrderCreateRequest.builder().cartDetailIds(cartIds(user)).build()).getOverlaps();
    }

    private Long submit(User user, Long... confirmedOrderIds) {
        return orderEmpService.submitOrderRequest(user.getId(), OrderCreateRequest.builder()
                .cartDetailIds(cartIds(user)).confirmedOverlapOrderIds(List.of(confirmedOrderIds)).build());
    }

    private List<OrderRequest> ordersOf(User user) {
        return orderRepository.findAllByRequestUser_IdOrderByRequestDateDesc(user.getId());
    }
}
