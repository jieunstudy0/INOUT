package com.jstudy.inout.order.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.dto.CartAddRequest;
import com.jstudy.inout.order.dto.CartResponse;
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
import java.util.List;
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
 * 장바구니 다시 담기 — 삭제(또는 발주)한 상품을 다시 담으면 장바구니에 보여야 한다.
 * (버그: 삭제된 줄을 찾아 수량만 올려, "담겼습니다"라고 답하고도 장바구니에 보이지 않았다. [추천 전부 담기]가 안 되던 원인)
 */
@SpringBootTest
@ActiveProfiles("test")
class CartReAddFlowTest {

    @MockBean private MailComponent mailComponent;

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
    private User employee;
    private Item item;

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        Store store = f.store("장바구니매장");
        employee = f.user(store, "cart-emp");
        item = f.item("다시담기상품", 100);
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> cartRepository.findByUser_Id(employee.getId()).ifPresent(cart -> {
            cartDetailRepository.deleteAll(cartDetailRepository.findAll().stream()
                    .filter(d -> d.getCart().getCartId().equals(cart.getCartId())).toList());
            cartRepository.delete(cart);
        }));
        f.cleanUp();
    }

    @Test
    @DisplayName("삭제한 상품을 다시 담으면 새 수량으로 장바구니에 보인다")
    void reAddAfterDelete_isVisible() {
        add(5);
        cartEmpService.deleteSelectedCartItems(employee.getId(), List.of(onlyLineId()));
        assertThat(cartEmpService.getCartList(employee.getId()).getItems()).isEmpty();

        add(3);

        CartResponse cart = cartEmpService.getCartList(employee.getId());
        assertThat(cart.getItems()).hasSize(1);
        assertThat(quantityOf(cart)).isEqualTo(3);   // 지워진 5에 더한 8이 아니라 새로 담은 3
    }

    @Test
    @DisplayName("같은 상품을 담고 지우기를 여러 번 해도(지워진 줄이 여러 개) 다시 담기가 실패하지 않는다")
    void reAddWithManyDeletedRows_noError() {
        for (int i = 0; i < 3; i++) {
            add(2);
            cartEmpService.deleteSelectedCartItems(employee.getId(), List.of(onlyLineId()));
        }

        add(4);
        add(1);   // 담겨 있는 줄에 더해진다

        CartResponse cart = cartEmpService.getCartList(employee.getId());
        assertThat(cart.getItems()).hasSize(1);
        assertThat(quantityOf(cart)).isEqualTo(5);
    }

    private void add(int qty) {
        CartAddRequest request = new CartAddRequest();
        ReflectionTestUtils.setField(request, "itemId", item.getItemId());
        ReflectionTestUtils.setField(request, "quantity", qty);
        cartEmpService.addToCart(employee.getId(), request);
    }

    private Long onlyLineId() {
        List<CartResponse.CartItemResponse> items = cartEmpService.getCartList(employee.getId()).getItems();
        assertThat(items).hasSize(1);
        return items.get(0).getCartId();
    }

    private int quantityOf(CartResponse cart) {
        return cart.getItems().get(0).getQuantity();
    }
}
