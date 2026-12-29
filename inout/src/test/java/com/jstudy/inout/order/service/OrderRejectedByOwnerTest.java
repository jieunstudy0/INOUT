package com.jstudy.inout.order.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.order.dto.OrderRejectRequest;
import com.jstudy.inout.order.dto.OwnerOrderModifyRequest;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/** 점주가 반려한 기안과 본사가 반려한 발주를 매장 화면에서 구분한다 (점주가 반려했는데 "본사 반려"로 보이던 문제). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class OrderRejectedByOwnerTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private OrderOwnerService orderOwnerService;
    @Autowired private OrderEmpService orderEmpService;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private EntityManager em;

    private Store store;
    private User owner;
    private User employee;
    private Item item;
    private OrderRequest order;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        store = storeRepository.save(Store.builder().name("반려매장-" + suffix).address("서울").build());
        owner = user("점주", "rejowner-" + suffix);
        employee = user("직원", "rejemp-" + suffix);
        em.persist(DepositAccount.builder().store(store).balance(100_000L).build());
        ItemCategory category = ItemCategory.builder().categoryName("반려-" + suffix).build();
        em.persist(category);
        item = Item.builder().name("원두-" + suffix).category(category).unitPrice(1_000L).currentStock(10).minStockLevel(0).deleted(false).build();
        em.persist(item);
        order = OrderRequest.builder().requestUser(employee).status(OrderStatus.REQUESTED).totalPrice(1_000L)
                .requestDate(LocalDateTime.now()).receiverName("수령인").receiverPhone("010-0000-0000").destinationAddress("서울").build();
        em.persist(order);
        em.persist(OrderDetail.builder().orderRequest(order).item(item).requestQuantity(1)
                .itemPriceSnapshot(1_000L).status(OrderDetailStatus.WAITING).build());
        em.flush();
        em.clear();
    }

    @Test
    @DisplayName("점주가 결제 전에 반려한 기안은 점주와 직원 상세 모두 '점주 반려'다")
    void rejectedByOwner() {
        assertRejectedByOwner(false);   // 아직 반려 전

        orderOwnerService.rejectDraft(owner.getId(), order.getId(), OrderRejectRequest.builder().reason("재고 있음").build());

        assertRejectedByOwner(true);
    }

    @Test
    @DisplayName("점주가 결제한 뒤 반려된 발주는 본사 반려다")
    void rejectedByHq() {
        orderOwnerService.modifyAndApprove(owner.getId(), order.getId(), OwnerOrderModifyRequest.builder()
                .items(List.of(OwnerOrderModifyRequest.ItemLine.builder().itemId(item.getItemId()).quantity(1).build())).build());
        // 본사 반려는 별도 트랜잭션이라 이 테스트의 자료를 보지 못한다. 반려가 남기는 상태만 바꾼다
        em.find(OrderRequest.class, order.getId()).updateStatus(OrderStatus.REJECTED);

        assertRejectedByOwner(false);
    }

    private void assertRejectedByOwner(boolean expected) {
        em.flush();
        em.clear();
        assertThat(orderOwnerService.getStoreOrderDetail(owner.getId(), order.getId()).isRejectedByOwner()).isEqualTo(expected);
        assertThat(orderEmpService.getOrderDetails(employee.getId(), store.getId(), order.getId()).isRejectedByOwner()).isEqualTo(expected);
    }

    private User user(String name, String email) {
        return userRepository.save(User.builder().email(email + "@test.com").password("x").name(name)
                .phone("010-0000-0000").birthday(LocalDate.of(1990, 1, 1)).store(store).build());
    }
}
