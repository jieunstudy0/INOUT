package com.jstudy.inout.order.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.notification.service.Notifier;
import com.jstudy.inout.order.dto.OrderRejectRequest;
import com.jstudy.inout.order.dto.OwnerOrderCreateRequest;
import com.jstudy.inout.order.dto.OwnerOrderModifyRequest;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 같은 상품을 서로 다른 순서로 담은 발주 두 건을 동시에 처리해도 교착 상태가 되지 않는다.
 *
 * 한쪽은 A→B, 다른 쪽은 B→A로 상품을 잠그면 서로를 기다리다 MySQL이 한쪽을 취소한다.
 * 상품을 늘 itemId 오름차순으로 잠그면 뒤에 온 쪽이 첫 상품에서 기다렸다가 차례로 처리된다.
 */
@SpringBootTest
@ActiveProfiles("test")
class ItemLockOrderTest {

    private static final int ROUNDS = 20;
    private static final int STOCK = 1_000;
    private static final long PRICE = 1_000L;

    @MockBean private MailComponent mailComponent;
    @MockBean private DeliveryService deliveryService;
    @MockBean private Notifier notifier;

    @Autowired private OrderApprovalTxService orderApprovalTxService;
    @Autowired private OrderOwnerService orderOwnerService;
    @Autowired private OrderChangeService orderChangeService;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository itemCategoryRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private OrderRequestRepository orderRequestRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private DepositAccountRepository depositAccountRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private ExecutorService pool;
    private final List<Store> stores = new ArrayList<>();
    private final List<User> owners = new ArrayList<>();
    private User employee;   // 첫 번째 매장 직원
    private ItemCategory category;
    private List<Item> items;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
        pool = Executors.newFixedThreadPool(2);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        tx.executeWithoutResult(s -> {
            for (int i = 0; i < 2; i++) {
                Store store = storeRepository.save(Store.builder().name("잠금순서매장" + i + "-" + suffix).address("서울").build());
                stores.add(store);
                owners.add(userRepository.save(User.builder().email("lock" + i + "-" + suffix + "@test.com").password("x")
                        .name("점주").phone("010-0000-0000").birthday(LocalDate.of(1990, 1, 1)).store(store).build()));
                depositAccountRepository.save(DepositAccount.builder().store(store).balance(1_000_000_000L).build());
            }
            employee = userRepository.save(User.builder().email("lockemp-" + suffix + "@test.com").password("x")
                    .name("직원").phone("010-0000-0000").birthday(LocalDate.of(1990, 1, 1)).store(stores.get(0)).build());
            category = itemCategoryRepository.save(ItemCategory.builder().categoryName("잠금순서-" + suffix).build());
            // HashMap은 번호가 16 차이 나는 상품을 같은 칸에 담은 순서대로 꺼낸다. 그런 짝이 생기게 넉넉히 만든다
            // 상품이 몇 개뿐이면 MySQL이 상품 표를 통째로 훑어(번호 순서로 잠겨) 문제가 가려지므로 실제처럼 많이 넣는다
            items = IntStream.range(0, 400).mapToObj(i -> itemRepository.save(item("잠금" + i + "-" + suffix))).toList();
        });
        jdbc.execute("ANALYZE TABLE item");
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
        for (Store store : stores) {
            jdbc.update("DELETE h FROM deposit_history h JOIN deposit_account a ON h.deposit_account_id = a.id WHERE a.store_id = ?", store.getId());
            jdbc.update("DELETE FROM deposit_account WHERE store_id = ?", store.getId());
        }
        Integer categoryId = category.getCategoryId();
        jdbc.update("DELETE h FROM stock_usage_history h JOIN item i ON h.item_id = i.item_id WHERE i.category_id = ?", categoryId);
        jdbc.update("DELETE d FROM order_detail d JOIN item i ON d.item_id = i.item_id WHERE i.category_id = ?", categoryId);
        owners.add(employee);
        for (User owner : owners) {
            jdbc.update("DELETE FROM order_request WHERE request_user_id = ?", owner.getId());
        }
        jdbc.update("DELETE FROM item WHERE category_id = ?", categoryId);
        itemCategoryRepository.deleteById(category.getCategoryId());
        userRepository.deleteAllById(owners.stream().map(User::getId).toList());
        storeRepository.deleteAllById(stores.stream().map(Store::getId).toList());
    }

    @Test
    @DisplayName("[발주 전체 승인] 같은 상품을 거꾸로 담은 발주 두 건을 동시에 승인해도 둘 다 승인되고 재고가 정확히 빠진다")
    void approveOrders_oppositeItemOrder_noDeadlock() throws Exception {
        List<Item> forward = items.subList(0, 8);
        List<Item> backward = reversed(forward);

        OrderRequest a = paidOrder(owners.get(0), forward);
        OrderRequest b = paidOrder(owners.get(1), backward);
        fillOtherOrders();
        String keyA = key(a), keyB = key(b);

        // 가운데 상품을 먼저 잠가 두 승인이 상품을 잠그는 도중에 멈추게 한 뒤 놓아준다 (겹치는 순간을 우연에 맡기지 않는다)
        List<Future<Boolean>> approvals = new ArrayList<>();
        tx.executeWithoutResult(s -> {
            itemRepository.findByIdWithLock(forward.get(4).getItemId()).orElseThrow();
            approvals.add(pool.submit(() -> orderApprovalTxService.processSingleOrderApproval(a.getId(), owners.get(0).getId(), keyA)));
            await(() -> lockWaits() >= 1);
            approvals.add(pool.submit(() -> orderApprovalTxService.processSingleOrderApproval(b.getId(), owners.get(1).getId(), keyB)));
            await(() -> lockWaits() >= 2);
        });

        List<String> failures = new ArrayList<>();
        for (Future<Boolean> approval : approvals) {
            collectFailure(failures, approval);
        }
        assertThat(failures).as("실패한 승인").isEmpty();
        assertThat(forward).allSatisfy(item -> assertThat(itemRepository.findById(item.getItemId()).orElseThrow().getCurrentStock())
                .isEqualTo(STOCK - 2));
    }

    @Test
    @DisplayName("[점주 직접 발주] 두 점주가 같은 상품을 거꾸로 담아 동시에 발주해도 둘 다 결제된다")
    void createOwnerOrders_oppositeItemOrder_noDeadlock() throws Exception {
        List<Item> forward = new ArrayList<>(items.subList(0, 5));
        forward.addAll(items.subList(16, 21));
        List<Item> backward = reversed(forward);

        List<String> failures = new ArrayList<>();
        for (int round = 0; round < ROUNDS; round++) {
            runTogether(failures,
                    () -> orderOwnerService.createOwnerOrder(owners.get(0).getId(), cart(forward)),
                    () -> orderOwnerService.createOwnerOrder(owners.get(1).getId(), cart(backward)));
        }

        assertThat(failures).as("실패한 발주").isEmpty();
        long paid = ROUNDS * PRICE * forward.size();
        assertThat(stores).allSatisfy(store -> assertThat(depositAccountRepository.findByStoreId(store.getId()).orElseThrow().getBalance())
                .isEqualTo(1_000_000_000L - paid));
    }

    enum OwnerAction { 기안_결제, 기안_반려, 수량_변경, 발주_취소 }

    @ParameterizedTest(name = "[점주 {0}] 같은 상품을 거꾸로 담은 다른 발주를 본사가 승인하는 중에도 둘 다 처리된다")
    @EnumSource(OwnerAction.class)
    void ownerAction_duringHqApproval_noDeadlock(OwnerAction action) throws Exception {
        List<Item> forward = items.subList(0, 8);
        OrderRequest hq = paidOrder(owners.get(1), forward);
        boolean draft = action == OwnerAction.기안_결제 || action == OwnerAction.기안_반려;
        OrderRequest mine = order(employee, reversed(forward), draft ? OrderStatus.REQUESTED : OrderStatus.ORDERED);
        fillOtherOrders();
        String hqKey = key(hq);
        Callable<?> job = ownerJob(action, mine, forward, 1);

        List<Future<?>> results = new ArrayList<>();
        tx.executeWithoutResult(s -> {
            itemRepository.findByIdWithLock(forward.get(4).getItemId()).orElseThrow();
            results.add(pool.submit(() -> orderApprovalTxService.processSingleOrderApproval(hq.getId(), owners.get(1).getId(), hqKey)));
            await(() -> lockWaits() >= 1);
            results.add(pool.submit(job));
            await(() -> lockWaits() >= 2 || results.get(1).isDone());   // 상품을 잠그지 않으면 기다리지 않고 끝난다
        });

        List<String> failures = new ArrayList<>();
        for (Future<?> result : results) {
            collectFailure(failures, result);
        }
        assertThat(failures).as("실패한 처리").isEmpty();
    }

    enum Payment { 직접_발주, 기안_결제, 수량_변경 }

    @ParameterizedTest(name = "[1일 한도 — {0}] 같은 사람의 결제 두 건이 겹쳐도 한도를 넘겨 결제되지 않는다")
    @EnumSource(Payment.class)
    void concurrentPayments_respectDailyLimit(Payment payment) throws Exception {
        User payer = payment == Payment.직접_발주 ? owners.get(0) : employee;
        jdbc.update("UPDATE user SET daily_deposit_limit = ? WHERE user_id = ?", PRICE * 3, payer.getId());   // 한 건(2,000원)만 들어간다
        List<Callable<?>> jobs = new ArrayList<>();
        for (List<Item> lines : List.of(items.subList(0, 2), items.subList(2, 4))) {
            jobs.add(switch (payment) {
                case 직접_발주 -> () -> orderOwnerService.createOwnerOrder(payer.getId(), cart(lines));
                case 기안_결제 -> ownerJob(OwnerAction.기안_결제, order(payer, lines, OrderStatus.REQUESTED), lines, 1);
                case 수량_변경 -> ownerJob(OwnerAction.수량_변경, order(payer, lines, OrderStatus.ORDERED), lines, 2);
            });
        }

        List<Future<?>> results = new ArrayList<>();
        tx.executeWithoutResult(s -> {
            userRepository.findByIdForUpdate(payer.getId()).orElseThrow();
            jobs.forEach(job -> results.add(pool.submit(job)));
            await(() -> lockWaits() >= 2);
        });

        List<String> failures = new ArrayList<>();
        for (Future<?> result : results) {
            collectFailure(failures, result);
        }
        assertThat(failures).as("한도를 넘는 한 건만 거절").singleElement().asString().contains("한도");
        assertThat(jdbc.queryForObject("SELECT today_used_deposit FROM user WHERE user_id = ?", Long.class, payer.getId()))
                .as("오늘 사용한 금액").isEqualTo(PRICE * 2);
        assertThat(depositAccountRepository.findByStoreId(stores.get(0).getId()).orElseThrow().getBalance())
                .isEqualTo(1_000_000_000L - PRICE * 2);
    }

    @Test
    @DisplayName("[1일 한도] 어제 한도를 다 썼어도 오늘은 결제되고, 오늘 쓴 금액만 저장된다")
    void yesterdayUsage_doesNotBlockToday() {
        User payer = owners.get(0);
        jdbc.update("UPDATE user SET daily_deposit_limit = ?, today_used_deposit = ?, deposit_used_date = ? WHERE user_id = ?",
                PRICE * 3, PRICE * 3, LocalDate.now().minusDays(1), payer.getId());

        orderOwnerService.createOwnerOrder(payer.getId(), cart(items.subList(0, 2)));

        assertThat(userRepository.findById(payer.getId()).orElseThrow().depositUsedOn(LocalDate.now())).isEqualTo(PRICE * 2);
    }

    @Test
    @DisplayName("[수량 변경] 같은 발주의 변경 두 건이 겹쳐도 앞 변경까지 반영한 차액만 결제한다")
    void concurrentQuantityChanges_settleFromLatestQuantity() throws Exception {
        List<Item> lines = items.subList(0, 2);
        OrderRequest order = order(employee, lines, OrderStatus.ORDERED);
        List<Callable<?>> jobs = List.of(
                ownerJob(OwnerAction.수량_변경, order, lines, 2),
                ownerJob(OwnerAction.수량_변경, order, lines, 5));

        List<Future<?>> results = new ArrayList<>();
        tx.executeWithoutResult(s -> {
            orderRequestRepository.findByIdForUpdate(order.getId()).orElseThrow();
            // 화면에서는 직원의 수정 요청을 먼저 읽고 발주를 잠근다. 그래서 트랜잭션이 보는 시점이 잠금보다 앞선다
            jobs.forEach(job -> results.add(pool.submit(() -> tx.execute(inner -> {
                userRepository.findById(owners.get(0).getId()).orElseThrow();
                try {
                    return job.call();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }))));
            await(() -> lockWaits() >= 2);
        });
        for (Future<?> result : results) {
            result.get(60, TimeUnit.SECONDS);
        }

        long total = jdbc.queryForObject("SELECT SUM(request_quantity * item_price_snapshot) FROM order_detail WHERE order_id = ?", Long.class, order.getId());
        assertThat(1_000_000_000L - depositAccountRepository.findByStoreId(stores.get(0).getId()).orElseThrow().getBalance())
                .as("더 결제한 금액 = 마지막 금액 - 처음 금액").isEqualTo(total - PRICE * 2);
    }

    /** 첫 번째 매장 점주가 이 발주를 처리하는 일. quantity는 결제·변경 뒤의 품목별 수량 */
    private Callable<?> ownerJob(OwnerAction action, OrderRequest order, List<Item> lines, int quantity) {
        Long ownerId = owners.get(0).getId();
        return switch (action) {
            case 기안_결제 -> () -> orderOwnerService.modifyAndApprove(ownerId, order.getId(), OwnerOrderModifyRequest.builder()
                    .items(lines.stream().map(i -> OwnerOrderModifyRequest.ItemLine.builder().itemId(i.getItemId()).quantity(quantity).build()).toList())
                    .build());
            case 기안_반려 -> () -> {
                orderOwnerService.rejectDraft(ownerId, order.getId(), OrderRejectRequest.builder().reason("수량 확인").build());
                return null;
            };
            case 수량_변경 -> {
                List<OrderChangeService.LineQuantity> next = jdbc.queryForList(
                        "SELECT order_detail_id FROM order_detail WHERE order_id = ?", Long.class, order.getId()).stream()
                        .map(id -> new OrderChangeService.LineQuantity(id, Math.max(quantity, 2))).toList();
                yield () -> orderChangeService.changeQuantities(ownerId, order.getId(), next);
            }
            case 발주_취소 -> () -> orderChangeService.cancel(ownerId, order.getId(), "수량 확인");
        };
    }

    /** 두 일을 같은 순간에 시작하고, 실패하면 이유를 모은다. */
    private void runTogether(List<String> failures, Callable<?> first, Callable<?> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        List<Future<?>> results = new ArrayList<>();
        for (Callable<?> job : List.of(first, second)) {
            results.add(pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return job.call();
            }));
        }
        for (Future<?> result : results) {
            collectFailure(failures, result);
        }
    }

    private static void collectFailure(List<String> failures, Future<?> result) throws Exception {
        try {
            result.get(60, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            failures.add(e.getCause().toString());
        }
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("20초 안에 두 작업이 겹쳐야 한다").isLessThan(deadline);
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(200));   // innodb_trx는 0.1초보다 자주 읽으면 갱신되지 않는다
        }
    }

    /** 잠금을 기다리는 트랜잭션 수 */
    private int lockWaits() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.innodb_trx WHERE trx_state = 'LOCK WAIT'", Integer.class);
    }

    private void fillOtherOrders() {
        // 발주가 몇 건뿐이면 MySQL이 발주 품목 표를 통째로 훑어 두 승인이 거기서 한 줄로 서므로, 다른 발주를 채워 둔다
        for (int i = 0; i < 60; i++) {
            paidOrder(owners.get(0), items.subList(20 + i, 28 + i));
        }
        jdbc.execute("ANALYZE TABLE order_detail, order_request");
    }

    private OrderRequest paidOrder(User owner, List<Item> lines) {
        return order(owner, lines, OrderStatus.ORDERED);
    }

    private OrderRequest order(User owner, List<Item> lines, OrderStatus status) {
        return tx.execute(s -> {
            OrderRequest order = orderRequestRepository.save(OrderRequest.builder().requestUser(owner).status(status)
                    .totalPrice(PRICE * lines.size()).requestDate(LocalDateTime.now())
                    .receiverName("수령인").receiverPhone("010-0000-0000").destinationAddress("서울").build());
            for (Item item : lines) {
                orderDetailRepository.save(OrderDetail.builder().orderRequest(order).item(item).requestQuantity(1)
                        .itemPriceSnapshot(PRICE).status(OrderDetailStatus.WAITING).build());
            }
            return order;
        });
    }

    private String key(OrderRequest order) {
        return tx.execute(s -> orderRequestRepository.findById(order.getId()).orElseThrow().quantityKey());
    }

    private static OwnerOrderCreateRequest cart(List<Item> lines) {
        return OwnerOrderCreateRequest.builder().items(lines.stream()
                .map(i -> OwnerOrderCreateRequest.ItemLine.builder().itemId(i.getItemId()).quantity(1).build()).toList()).build();
    }

    private static List<Item> reversed(List<Item> source) {
        List<Item> copy = new ArrayList<>(source);
        Collections.reverse(copy);
        return copy;
    }

    private Item item(String name) {
        return Item.builder().name(name).category(category).unitPrice(PRICE).currentStock(STOCK).minStockLevel(0).deleted(false).build();
    }
}
