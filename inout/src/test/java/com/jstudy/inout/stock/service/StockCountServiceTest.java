package com.jstudy.inout.stock.service;

import java.util.Map;
import com.jstudy.inout.stock.entity.StockCountSheet.AiReading;
import com.jstudy.inout.stock.entity.StockCountReceiptSource;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.dto.count.StockCountLineResponse;
import com.jstudy.inout.stock.dto.count.StockCountSheetResponse;
import com.jstudy.inout.stock.dto.count.StockCountSubmitRequest;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StockCountReason;
import com.jstudy.inout.stock.entity.StockCountStatus;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.entity.StoreStockChangeType;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import jakarta.persistence.EntityManager;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 매장 재고 실사 — 재고를 바꾸는 코드라 실패 경우를 중심으로 검사한다.
 * - 반영량은 "실재고 - 출력 시점 매장 재고"이고, 출력 이후의 사용을 덮어쓰지 않는다.
 * - 한 상품이라도 0 미만이 되면 아무것도 바뀌지 않는다(전부 검사 후 반영).
 * - 같은 실사표를 두 번 승인해도 한 번만 반영된다.
 * - 다른 매장의 실사표는 보거나 승인할 수 없다.
 */
@SpringBootTest
@ActiveProfiles("test")
class StockCountServiceTest {

    @MockBean private MailComponent mailComponent;

    @Autowired private StockCountService stockCountService;
    @Autowired private StockCountSheetRepository sheetRepository;
    @Autowired private StoreStockHistoryRepository historyRepository;
    @Autowired private ItemRepository itemRepository;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private EntityManager entityManager;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ItemCategoryRepository categoryRepository;
    @Autowired private StoreStockRepository storeStockRepository;
    @Autowired private OrderRequestRepository orderRepository;
    @Autowired private OrderDetailRepository orderDetailRepository;
    @Autowired private DeliveryRepository deliveryRepository;

    private StoreStockFixture f;
    private Store store;
    private Store otherStore;
    private User owner;
    private User employee;
    private User otherOwner;

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        store = f.store("실사매장");
        otherStore = f.store("다른매장");
        owner = f.user(store, "count-owner");
        employee = f.user(store, "count-emp");
        otherOwner = f.user(otherStore, "count-other-owner");
    }

    @AfterEach
    void tearDown() {
        f.cleanUp();
    }

    // ── 만들기 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("실사표에는 소속 매장의 저재고·최근 사용 상품만 오르고, 위치 순서로 줄 번호가 매겨진다")
    void createSheet_picksOwnStoreLowAndRecentlyUsed() {
        StoreStock low = f.storeStock(store, f.item("저재고", 100), 2, 5, "B-02");
        StoreStock used = f.storeStock(store, f.item("최근사용", 100), 50, 5, "A-01");
        StoreStock normal = f.storeStock(store, f.item("정상", 100), 50, 5, "A-02");
        StoreStock otherLow = f.storeStock(otherStore, f.item("남의매장", 100), 0, 5, "A-00");
        f.useRecord(used, employee);

        Long sheetId = stockCountService.createSheet(employee.getId(), false);
        f.sheetIds.add(sheetId);
        StockCountSheetResponse sheet = stockCountService.getSheet(employee.getId(), sheetId);

        assertThat(sheet.getLines()).extracting(StockCountLineResponse::getStoreStockId)
                .containsExactly(used.getId(), low.getId())
                .doesNotContain(normal.getId(), otherLow.getId());
        assertThat(sheet.getLines().get(1).getReason()).isEqualTo(StockCountReason.LOW_STOCK);
        assertThat(sheet.getLines().get(1).getSystemQty()).isEqualTo(2);
        assertThat(sheet.getLines().get(0).getReason()).isEqualTo(StockCountReason.RECENT_USE);
    }

    @Test
    @DisplayName("전체 실사표에는 소속 매장의 모든 상품이 한 번씩 오르고, 부족·최근 사용 이유는 그대로 남는다")
    void createSheet_full_picksEveryItemOfOwnStore() {
        StoreStock low = f.storeStock(store, f.item("저재고", 100), 2, 5, "B-02");
        StoreStock used = f.storeStock(store, f.item("최근사용", 100), 50, 5, "A-01");
        StoreStock normal = f.storeStock(store, f.item("정상", 100), 50, 5, "A-02");
        f.storeStock(otherStore, f.item("남의매장", 100), 0, 5, "A-00");
        StoreStock removed = f.storeStock(store, f.item("삭제상품", 100), 50, 5, "A-03");
        f.tx.executeWithoutResult(t -> itemRepository.findById(removed.getItem().getItemId()).orElseThrow().delete());
        f.useRecord(used, employee);

        StockCountSheetResponse sheet = stockCountService.getSheet(employee.getId(), fullSheet());

        assertThat(sheet.isFullCount()).isTrue();
        assertThat(sheet.getLines()).extracting(StockCountLineResponse::getStoreStockId)
                .containsExactly(used.getId(), normal.getId(), low.getId());
        assertThat(sheet.getLines()).extracting(StockCountLineResponse::getReason)
                .containsExactly(StockCountReason.RECENT_USE, StockCountReason.FULL_COUNT, StockCountReason.LOW_STOCK);
        assertThat(stockCountService.getRecentSheets(employee.getId(), null).get(0).isFullCount()).isTrue();
    }

    @Test
    @DisplayName("확인할 상품이 없으면 일반 실사표는 만들 수 없고, 전체 실사표는 만들 수 있다. 상품이 하나도 없는 매장은 둘 다 안 된다")
    void createSheet_full_worksWhenNothingNeedsCheck() {
        assertThatThrownBy(() -> stockCountService.createSheet(employee.getId(), true))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_NO_TARGET);
        f.storeStock(store, f.item("정상만", 100), 50, 5, null);

        assertThatThrownBy(() -> stockCountService.createSheet(employee.getId(), false))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_NO_TARGET);
        assertThat(stockCountService.getSheet(employee.getId(), fullSheet()).getLines()).hasSize(1);
    }

    @Test
    @DisplayName("같은 상품이 매일 실사와 전체 실사에 모두 올라도, 같은 차이를 두 번 빼지 않는다")
    void approve_overlappingSheets_sameDiffAppliedOnce() {
        StoreStock stock = f.storeStock(store, f.item("겹침", 100), 5, 5, null);
        Long daily = sheetWith(stock);
        Long full = fullSheet();
        submit(daily, 3);   // 둘 다 기록 5, 실제 3
        submit(full, 3);

        stockCountService.approve(daily, owner.getId());
        assertThat(f.qtyOf(stock)).isEqualTo(3);

        StockCountLineResponse line = stockCountService.getSheetForReview(owner.getId(), full).getLines().get(0);
        assertThat(line.getOtherCountQty()).isEqualTo(-2);
        assertThat(line.getExpectedAfterApply()).as("점주 화면의 예상 수량도 승인 결과와 같다").isEqualTo(3);

        var result = stockCountService.approve(full, owner.getId());
        assertThat(result.getUnchangedCount()).isEqualTo(1);
        assertThat(f.qtyOf(stock)).as("5 → 3 → 1이 되면 안 된다").isEqualTo(3);
        f.tx.executeWithoutResult(t -> assertThat(historyRepository.findAllByStoreStock_Id(stock.getId())).hasSize(1));
    }

    @Test
    @DisplayName("겹친 실사표 사이에 사용이 있었으면 사용한 수량은 그대로 두고, 나중에 승인한 실사의 숫자로 맞춘다")
    void approve_overlappingSheets_laterCountWins_keepsUse() {
        StoreStock stock = f.storeStock(store, f.item("겹침사용", 100), 10, 10, null);
        Long daily = sheetWith(stock);
        Long full = fullSheet();
        submit(daily, 8);
        submit(full, 10);                               // 다시 세어 보니 기록(10)과 같았다
        stockCountService.approve(daily, owner.getId()); // 10 → 8
        f.setQty(stock, 7);                              // 1개 사용

        stockCountService.approve(full, owner.getId());

        assertThat(f.qtyOf(stock)).as("실제 10개에서 1개 사용").isEqualTo(9);
    }

    @Test
    @DisplayName("예전 실사표를 나중에 승인해도, 더 나중에 낸 실사로 반영된 상품은 건너뛰고 나머지만 반영한다")
    void approve_olderSheetLater_skipsNewerCounted() {
        StoreStock recounted = f.storeStock(store, f.item("다시셈", 100), 5, 5, null);
        StoreStock blank = f.storeStock(store, f.item("새실사에서안셈", 100), 5, 5, null);
        Long old = sheetWith(recounted, blank);
        Long full = fullSheet();
        submit(old, 4, 4);
        submit(full, 3, null);                          // 나중에 다시 세니 3개, 다른 상품은 세지 않음
        stockCountService.approve(full, owner.getId());

        List<StockCountLineResponse> review = stockCountService.getSheetForReview(owner.getId(), old).getLines();
        assertThat(review).filteredOn(l -> l.getStoreStockId().equals(recounted.getId())).singleElement().satisfies(l -> {
            assertThat(l.getNewerCountedAt()).isNotNull();
            assertThat(l.getExpectedAfterApply()).isEqualTo(3);
        });
        assertThat(review).filteredOn(l -> l.getStoreStockId().equals(blank.getId())).singleElement().satisfies(l -> {
            assertThat(l.getNewerCountedAt()).isNull();
            assertThat(l.getExpectedAfterApply()).isEqualTo(4);
        });

        var result = stockCountService.approve(old, owner.getId());

        assertThat(result.getSkippedCount()).isEqualTo(1);
        assertThat(result.getDecreasedCount()).isEqualTo(1);
        assertThat(f.qtyOf(recounted)).as("나중에 센 3개 그대로").isEqualTo(3);
        assertThat(f.qtyOf(blank)).isEqualTo(4);
        assertThat(statusOf(old)).isEqualTo(StockCountStatus.APPLIED);
        assertThat(lineOf(old, recounted).getAppliedDiff()).as("반영하지 않은 줄").isNull();
    }

    @Test
    @DisplayName("새 실사를 승인하면, 센 상품이 모두 새 실사와 겹치는 예전 실사표는 '최근 실사로 대체됨'으로 정리된다")
    void approve_closesFullyCoveredOlderSheet() {
        StoreStock a = f.storeStock(store, f.item("대체A", 100), 5, 5, null);
        StoreStock b = f.storeStock(store, f.item("대체B", 100), 5, 5, null);
        Long old = sheetWith(a, b);
        Long full = fullSheet();
        submit(old, 4, null);                           // B는 세지 않았으니 A만 겹치면 된다
        submit(full, 3, null);

        var result = stockCountService.approve(full, owner.getId());

        assertThat(result.getSupersededSheetCount()).isEqualTo(1);
        assertThat(statusOf(old)).isEqualTo(StockCountStatus.SUPERSEDED);
        assertThat(statusOf(full)).isEqualTo(StockCountStatus.APPLIED);
        assertThat(f.qtyOf(a)).isEqualTo(3);
        assertThat(f.qtyOf(b)).isEqualTo(5);
        assertThatThrownBy(() -> stockCountService.approve(old, owner.getId()))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_INVALID_STATUS);
        assertThatThrownBy(() -> stockCountService.reject(old, owner.getId(), "다시"))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_INVALID_STATUS);
    }

    @Test
    @DisplayName("정리하지 않는 실사표: 일부만 겹침 · 작성 중 · 더 나중에 냄 · 다른 매장")
    void approve_keepsSheetsThatStillMatter() {
        StoreStock a = f.storeStock(store, f.item("남김A", 100), 5, 5, null);
        StoreStock b = f.storeStock(store, f.item("남김B", 100), 5, 5, null);
        StoreStock other = f.storeStock(otherStore, f.item("남김남의매장", 100), 5, 5, null);
        Long partly = sheetWith(a, b);
        Long writing = fullSheet();
        Long approved = fullSheet();
        Long later = fullSheet();
        Long othersSheet = stockCountService.createSheet(otherOwner.getId(), true);
        f.sheetIds.add(othersSheet);
        Long otherLine = stockCountService.getSheet(otherOwner.getId(), othersSheet).getLines().get(0).getLineId();
        stockCountService.submit(othersSheet, otherOwner.getId(),
                new StockCountSubmitRequest(List.of(new StockCountSubmitRequest.Line(otherLine, 4))));
        submit(partly, 4, 4);
        submit(approved, 3, null);
        submit(later, 2, null);

        assertThat(stockCountService.approve(approved, owner.getId()).getSupersededSheetCount()).isZero();

        assertThat(statusOf(partly)).as("B를 반영해야 한다").isEqualTo(StockCountStatus.SUBMITTED);
        assertThat(statusOf(writing)).isEqualTo(StockCountStatus.OPEN);
        assertThat(statusOf(later)).isEqualTo(StockCountStatus.SUBMITTED);
        assertThat(statusOf(othersSheet)).isEqualTo(StockCountStatus.SUBMITTED);
        assertThat(f.qtyOf(other)).isEqualTo(5);
    }

    @Test
    @DisplayName("새 실사 두 장이 나눠서 덮어도, 마지막 상품까지 덮이는 순간 예전 실사표가 정리된다")
    void approve_closesOlderSheetCoveredByTwoSheets() {
        StoreStock a = f.storeStock(store, f.item("나눠덮음A", 100), 5, 5, null);
        StoreStock b = f.storeStock(store, f.item("나눠덮음B", 100), 5, 5, null);
        Long old = sheetWith(a, b);
        Long first = fullSheet();
        Long second = fullSheet();
        submit(old, 4, 4);
        submit(first, 3, null);
        submit(second, null, 2);

        stockCountService.approve(first, owner.getId());
        assertThat(statusOf(old)).isEqualTo(StockCountStatus.SUBMITTED);
        stockCountService.approve(second, owner.getId());

        assertThat(statusOf(old)).isEqualTo(StockCountStatus.SUPERSEDED);
        assertThat(f.qtyOf(a)).isEqualTo(3);
        assertThat(f.qtyOf(b)).isEqualTo(2);
    }

    @Test
    @DisplayName("두 실사표의 제출 시각이 똑같으면 나중에 만든 실사표를 더 최근 것으로 본다")
    void approve_sameSubmittedAt_laterSheetIsNewer() {
        StoreStock a = f.storeStock(store, f.item("같은시각A", 100), 5, 5, null);
        StoreStock b = f.storeStock(store, f.item("같은시각B", 100), 5, 5, null);
        Long old = sheetWith(a, b);
        Long first = fullSheet();
        Long second = fullSheet();
        submit(old, 4, null);
        submit(first, 4, 4);
        submit(second, 3, null);
        f.tx.executeWithoutResult(t -> entityManager.createQuery("update StockCountSheet s set s.submittedAt = :at where s.store.id = :storeId")
                .setParameter("at", LocalDateTime.of(2026, 12, 3, 9, 0)).setParameter("storeId", store.getId()).executeUpdate());

        assertThat(stockCountService.approve(second, owner.getId()).getSupersededSheetCount()).isEqualTo(1);

        assertThat(statusOf(old)).isEqualTo(StockCountStatus.SUPERSEDED);
        assertThat(stockCountService.approve(first, owner.getId()).getSkippedCount()).isEqualTo(1);
        assertThat(f.qtyOf(a)).isEqualTo(3);
        assertThat(f.qtyOf(b)).isEqualTo(4);
    }

    @Test
    @DisplayName("예전 실사표와 새 실사표를 동시에 승인해도 서로를 기다리다 멈추지 않고, 나중에 센 숫자가 남는다")
    void approve_oldAndNewAtOnce_noDeadlock() {
        StoreStock stock = f.storeStock(store, f.item("동시승인", 100), 5, 5, null);
        for (int i = 0; i < 10; i++) {
            f.setQty(stock, 5);
            Long old = fullSheet();
            Long full = fullSheet();
            submit(old, 4);
            submit(full, 3);

            CompletableFuture<Void> a = CompletableFuture.runAsync(() -> {
                try {
                    stockCountService.approve(old, owner.getId());
                } catch (InoutException e) {   // 새 실사표가 먼저 승인되어 이미 정리된 경우
                    assertThat(e.getCode()).isEqualTo(ErrorCode.STOCK_COUNT_INVALID_STATUS);
                }
            });
            CompletableFuture<Void> b = CompletableFuture.runAsync(() -> stockCountService.approve(full, owner.getId()));
            CompletableFuture.allOf(a, b).orTimeout(20, TimeUnit.SECONDS).join();

            assertThat(f.qtyOf(stock)).isEqualTo(3);
            assertThat(statusOf(old)).isIn(StockCountStatus.APPLIED, StockCountStatus.SUPERSEDED);
        }
    }

    @Test
    @DisplayName("실사표를 만든 시각과 다른 실사의 승인 시각이 똑같이 찍혀도 같은 차이를 두 번 빼지 않는다")
    void approve_countedAtSameInstantAsCreated_notAppliedTwice() {
        StoreStock stock = f.storeStock(store, f.item("같은시각승인", 100), 5, 5, null);
        Long old = fullSheet();
        Long full = fullSheet();
        submit(old, 4);
        submit(full, 3);
        stockCountService.approve(old, owner.getId());
        sameInstant(full);

        stockCountService.approve(full, owner.getId());

        assertThat(f.qtyOf(stock)).isEqualTo(3);
    }

    @Test
    @DisplayName("시각이 같아도 실사표를 만들기 전에 끝난 실사는 빼지 않는다 (이미 고친 수량에서 세기 시작했다)")
    void approve_countedBeforeCreatedAtSameInstant_stillApplied() {
        StoreStock stock = f.storeStock(store, f.item("같은시각생성", 100), 5, 5, null);
        Long old = fullSheet();
        submit(old, 4);
        stockCountService.approve(old, owner.getId());
        Long full = fullSheet();
        submit(full, 3);
        sameInstant(full);

        stockCountService.approve(full, owner.getId());

        assertThat(f.qtyOf(stock)).isEqualTo(3);
    }

    @Test
    @DisplayName("다른 실사를 승인하는 도중에 만든 실사표도 그 승인분을 두 번 빼지 않는다")
    void approve_sheetCreatedWhileOtherApproving_notAppliedTwice() throws Exception {
        StoreStock stock = f.storeStock(store, f.item("승인중생성", 100), 5, 5, null);
        Long old = fullSheet();
        submit(old, 4);

        // 승인이 이력까지 적었지만 아직 끝나지 않은 때에 실사표를 만든다. 실사표에는 승인 전 수량 5가 찍힌다.
        CompletableFuture<Long> creating = f.tx.execute(t -> {
            stockCountService.approve(old, owner.getId());
            entityManager.flush();
            var running = CompletableFuture.supplyAsync(() -> stockCountService.createSheet(employee.getId(), true));
            try {
                Thread.sleep(500);   // 수량을 읽게 둔다. MySQL은 줄을 저장할 때 재고 행 잠금을 기다리므로, 다 만들어지기를 기다리면 안 된다
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return running;
        });
        Long full = creating.get(10, TimeUnit.SECONDS);
        f.sheetIds.add(full);
        assertThat(onlyLine(full).getSystemQty()).isEqualTo(5);
        submit(full, 3);

        stockCountService.approve(full, owner.getId());

        assertThat(f.qtyOf(stock)).isEqualTo(3);
    }

    @Test
    @DisplayName("실사표를 만들며 수량을 읽은 직후 다른 승인이 끝나도, 수량과 이력 번호는 같은 순간의 값이다")
    void createSheet_otherApprovedBetweenReads_readsSameMoment() {
        StoreStock stock = f.storeStock(store, f.item("읽는중승인", 100), 5, 5, null);
        Long old = fullSheet();
        submit(old, 4);
        Long full = createSheetWhile(() -> stockCountService.approve(old, owner.getId()));
        assertThat(f.qtyOf(stock)).isEqualTo(4);
        assertThat(onlyLine(full).getSystemQty()).isEqualTo(5);
        submit(full, 3);

        stockCountService.approve(full, owner.getId());

        assertThat(f.qtyOf(stock)).isEqualTo(3);
    }

    @Test
    @DisplayName("이력 번호를 적지 않은 예전 실사표는 만든 시각으로 비교해, 같은 차이를 두 번 빼지 않는다")
    void approve_sheetWithoutHistoryId_comparesByTime() {
        StoreStock stock = f.storeStock(store, f.item("예전실사표", 100), 5, 5, null);
        Long old = fullSheet();
        Long full = fullSheet();
        submit(old, 4);
        submit(full, 3);
        stockCountService.approve(old, owner.getId());
        f.tx.executeWithoutResult(t -> {
            entityManager.createQuery("update StockCountLine l set l.lastCountHistoryId = null where l.sheet.id = :id")
                    .setParameter("id", full).executeUpdate();
            entityManager.createQuery("update StockCountSheet s set s.createdAt = :at where s.id = :id")
                    .setParameter("at", LocalDateTime.now().minusHours(1)).setParameter("id", full).executeUpdate();
        });

        stockCountService.approve(full, owner.getId());

        assertThat(f.qtyOf(stock)).isEqualTo(3);
    }

    /**
     * 실사표를 만들면서 수량은 이미 읽었고 이력 번호는 아직 읽지 않은 때에 다른 일을 끝낸다.
     * @SpyBean을 쓰면 이 테스트만을 위한 Spring 컨텍스트가 하나 더 생기므로, 이 호출 동안만 바꿔 끼운다.
     */
    private Long createSheetWhile(Runnable other) {
        Object target = AopTestUtils.getTargetObject(stockCountService);
        Object intercepting = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{StoreStockHistoryRepository.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("findLastIds")) {
                        CompletableFuture.runAsync(other).orTimeout(10, TimeUnit.SECONDS).join();
                    }
                    try {
                        return method.invoke(historyRepository, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        ReflectionTestUtils.setField(target, "historyRepository", intercepting);
        try {
            return fullSheet();
        } finally {
            ReflectionTestUtils.setField(target, "historyRepository", historyRepository);
        }
    }

    /** 매장의 실사 이력 시각을 이 실사표를 만든 시각과 똑같게 맞춘다 (시계가 1~16ms씩 건너뛰는 PC에서 실제로 생긴다) */
    private void sameInstant(Long sheetId) {
        LocalDateTime createdAt = sheetRepository.findById(sheetId).orElseThrow().getCreatedAt();
        f.tx.executeWithoutResult(t -> entityManager.createQuery("update StoreStockHistory h set h.createdAt = :at "
                        + "where h.storeStock.id in (select s.id from StoreStock s where s.store.id = :storeId)")
                .setParameter("at", createdAt).setParameter("storeId", store.getId()).executeUpdate());
    }

    @Test
    @DisplayName("예전 실사표를 다른 요청이 반려하는 중이면, 끝나기를 기다렸다가 반려된 것은 정리하지 않는다")
    void approve_olderSheetRejectedMeanwhile_keptOpen() throws Exception {
        StoreStock stock = f.storeStock(store, f.item("반려중", 100), 5, 5, null);
        Long old = sheetWith(stock);
        Long full = fullSheet();
        submit(old, 4);
        submit(full, 3);

        CompletableFuture<Integer> approving = f.tx.execute(t -> {
            sheetRepository.findByIdWithLock(old).orElseThrow().reject(owner, "다시 세어 주세요");
            sheetRepository.flush();
            var running = CompletableFuture.supplyAsync(() -> stockCountService.approve(full, owner.getId()).getSupersededSheetCount());
            try {
                Thread.sleep(500);   // 승인이 잠금을 기다리게 한 뒤 반려를 끝낸다
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return running;
        });

        assertThat(approving.get(10, TimeUnit.SECONDS)).isZero();
        assertThat(statusOf(old)).isEqualTo(StockCountStatus.OPEN);
        assertThat(f.qtyOf(stock)).isEqualTo(3);
    }

    @Test
    @DisplayName("더 나중에 낸 실사가 아직 승인되지 않았으면 건너뛰지 않는다")
    void approve_newerNotApproved_notSkipped() {
        StoreStock stock = f.storeStock(store, f.item("새실사대기", 100), 5, 5, null);
        Long old = sheetWith(stock);
        Long full = fullSheet();
        submit(old, 4);
        submit(full, 3);

        assertThat(stockCountService.approve(old, owner.getId()).getSkippedCount()).isZero();
        assertThat(f.qtyOf(stock)).isEqualTo(4);
        stockCountService.approve(full, owner.getId());
        assertThat(f.qtyOf(stock)).isEqualTo(3);
    }

    @Test
    @DisplayName("더 나중에 낸 실사로 반영된 상품은 예전 실사표의 영수증 값으로 정정할 수 없다")
    void correctToReceipt_newerCounted_rejected() {
        StoreStock stock = f.storeStock(store, f.item("예전정정", 100), 5, 5, null);
        Long old = sheetWith(stock);
        Long full = fullSheet();
        submit(old, 4);
        stockCountService.approve(old, owner.getId());
        stockCountService.recordAttachedReceipt(old, Map.of(1, new AiReading(1, true)), true, "/uploads/r.jpg");
        submit(full, 3);
        stockCountService.approve(full, owner.getId());
        Long lineId = onlyLine(old).getLineId();

        assertThatThrownBy(() -> stockCountService.correctLineToReceipt(old, lineId, owner.getId()))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE);
        assertThat(f.qtyOf(stock)).isEqualTo(3);
        assertThat(onlyLine(old).getCorrectedFromQty()).isNull();
    }

    private Long fullSheet() {
        Long sheetId = stockCountService.createSheet(employee.getId(), true);
        f.sheetIds.add(sheetId);
        return sheetId;
    }

    @Test
    @DisplayName("다른 매장 사용자는 실사표를 조회할 수 없다 (CROSS_STORE_FORBIDDEN)")
    void getSheet_otherStore_forbidden() {
        f.storeStock(store, f.item("조회", 10), 0, 5, null);
        Long sheetId = stockCountService.createSheet(employee.getId(), false);
        f.sheetIds.add(sheetId);

        assertThatThrownBy(() -> stockCountService.getSheet(otherOwner.getId(), sheetId))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN);
    }

    // ── 제출 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("실재고를 하나도 입력하지 않고 제출하면 STOCK_COUNT_EMPTY")
    void submit_allBlank_rejected() {
        Long sheetId = sheetWith(f.storeStock(store, f.item("빈제출", 10), 3, 5, null));

        assertThatThrownBy(() -> submit(sheetId, (Integer) null))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_EMPTY);
        assertThat(statusOf(sheetId)).isEqualTo(StockCountStatus.OPEN);
    }

    // ── 승인 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("출력 후 사용이 있었어도, 승인은 (실재고 - 출력 시점 재고)만큼만 지금 매장 재고에 더한다")
    void approve_appliesDiffFromSnapshot_keepsLaterMovements() {
        Item item = f.item("출력후사용", 100);
        StoreStock stock = f.storeStock(store, item, 5, 5, null);   // 출력 시점 5개
        Long sheetId = sheetWith(stock);
        f.setQty(stock, 3);                                         // 출력 후 2개 사용 → 지금 3개
        submit(sheetId, 4);                                         // 실재고 4개 → 출력 시점보다 1개 적음

        var result = stockCountService.approve(sheetId, owner.getId());

        // 실재고(4)로 덮어쓰면 출력 후 사용한 2개가 되살아난다. 차이(-1)만 반영해 3 - 1 = 2가 맞다.
        assertThat(f.qtyOf(stock)).isEqualTo(2);
        assertThat(result.getDecreasedCount()).isEqualTo(1);
        assertThat(statusOf(sheetId)).isEqualTo(StockCountStatus.APPLIED);
        assertThat(f.hqStockOf(item)).as("본사 재고는 그대로").isEqualTo(100);
        f.tx.executeWithoutResult(t -> assertThat(historyRepository.findAllByStoreStock_Id(stock.getId()))
                .filteredOn(h -> h.getType() == StoreStockChangeType.COUNT)
                .singleElement()
                .satisfies(h -> {
                    assertThat(h.getChangeQty()).isEqualTo(-1);
                    assertThat(h.getResultQty()).isEqualTo(2);
                }));
    }

    @Test
    @DisplayName("한 상품이라도 반영 후 0 미만이 되면 승인이 거절되고, 다른 상품 재고도 이력도 바뀌지 않는다")
    void approve_oneNegative_nothingApplied() {
        // itemId 오름차순으로 처리되므로, 늘어나는 상품 A를 먼저 만들어 앞에 둔다.
        StoreStock a = f.storeStock(store, f.item("늘어남", 10), 5, 10, null);
        StoreStock b = f.storeStock(store, f.item("음수됨", 10), 5, 10, null);
        Long sheetId = sheetWith(a, b);
        f.setQty(b, 0);         // 출력 후 B를 전부 사용
        submit(sheetId, 8, 2);  // A: +3, B: -3 → B는 0 - 3 = -3

        assertThatThrownBy(() -> stockCountService.approve(sheetId, owner.getId()))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_NEGATIVE_RESULT);

        assertThat(f.qtyOf(a)).as("A는 검사만 통과했을 뿐 반영되면 안 된다").isEqualTo(5);
        assertThat(f.qtyOf(b)).isEqualTo(0);
        f.tx.executeWithoutResult(t -> assertThat(historyRepository.findAllByStoreStock_Id(a.getId())).isEmpty());
        assertThat(statusOf(sheetId)).isEqualTo(StockCountStatus.SUBMITTED);
    }

    @Test
    @DisplayName("같은 실사표를 두 번 승인하면 두 번째는 STOCK_COUNT_INVALID_STATUS이고 재고는 한 번만 바뀐다")
    void approve_twice_appliedOnce() {
        StoreStock stock = f.storeStock(store, f.item("두번승인", 10), 5, 10, null);
        Long sheetId = sheetWith(stock);
        submit(sheetId, 7);

        stockCountService.approve(sheetId, owner.getId());
        assertThatThrownBy(() -> stockCountService.approve(sheetId, owner.getId()))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_INVALID_STATUS);

        assertThat(f.qtyOf(stock)).isEqualTo(7);
    }

    @Test
    @DisplayName("다른 매장 점주는 승인할 수 없고, 재고도 바뀌지 않는다")
    void approve_otherStoreOwner_forbidden() {
        StoreStock stock = f.storeStock(store, f.item("남의승인", 10), 5, 10, null);
        Long sheetId = sheetWith(stock);
        submit(sheetId, 9);

        assertThatThrownBy(() -> stockCountService.approve(sheetId, otherOwner.getId()))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN);
        assertThat(f.qtyOf(stock)).isEqualTo(5);
    }

    @Test
    @DisplayName("비워 둔 상품과 차이가 없는 상품은 재고·이력이 바뀌지 않는다")
    void approve_blankAndSame_untouched() {
        StoreStock same = f.storeStock(store, f.item("같음", 10), 4, 10, null);
        StoreStock blank = f.storeStock(store, f.item("안셈", 10), 4, 10, null);
        Long sheetId = sheetWith(same, blank);
        submit(sheetId, 4, null);

        var result = stockCountService.approve(sheetId, owner.getId());

        assertThat(result.getUnchangedCount()).isEqualTo(1);
        assertThat(f.qtyOf(same)).isEqualTo(4);
        assertThat(f.qtyOf(blank)).isEqualTo(4);
        f.tx.executeWithoutResult(t -> {
            assertThat(historyRepository.findAllByStoreStock_Id(same.getId())).isEmpty();
            assertThat(historyRepository.findAllByStoreStock_Id(blank.getId())).isEmpty();
        });
    }

    @Test
    @DisplayName("반려하면 작성 중으로 돌아가고 재고는 그대로이며, 다시 제출할 수 있다")
    void reject_returnsToOpen() {
        StoreStock stock = f.storeStock(store, f.item("반려", 10), 5, 10, null);
        Long sheetId = sheetWith(stock);
        submit(sheetId, 1);

        stockCountService.reject(sheetId, owner.getId(), "  1번 다시 세어 주세요  ");

        StockCountSheetResponse reloaded = stockCountService.getSheet(employee.getId(), sheetId);
        assertThat(reloaded.getStatus()).isEqualTo(StockCountStatus.OPEN);
        assertThat(reloaded.getRejectReason()).isEqualTo("1번 다시 세어 주세요");
        assertThat(f.qtyOf(stock)).isEqualTo(5);

        submit(sheetId, 5);
        assertThat(statusOf(sheetId)).isEqualTo(StockCountStatus.SUBMITTED);
    }

    // ── 제출 후 영수증 첨부 ─────────────────────────────────────────

    @Test
    @DisplayName("영수증 첨부: 직접 입력해 제출한 실사표에 붙이면 AI 값은 대조용으로만 남고, 제출한 실재고·매장 재고는 그대로다")
    void attachReceipt_afterSubmit_keepsCountsAndStock() {
        StoreStock stock = f.storeStock(store, f.item("첨부", 10), 5, 10, null);
        Long sheetId = sheetWith(stock);
        submit(sheetId, 4);
        assertThat(stockCountService.getSheetForAttach(employee.getId(), sheetId).getReceiptSource()).isNull();

        stockCountService.recordAttachedReceipt(sheetId, Map.of(1, new AiReading(3, true)), true, "/uploads/r.jpg");

        StockCountSheetResponse reloaded = stockCountService.getSheet(employee.getId(), sheetId);
        assertThat(reloaded.getReceiptSource()).isEqualTo(StockCountReceiptSource.ATTACHED);
        assertThat(reloaded.getPhotoUrl()).isEqualTo("/uploads/r.jpg");
        assertThat(reloaded.getStatus()).isEqualTo(StockCountStatus.SUBMITTED);
        assertThat(reloaded.getLines().get(0).getCountedQty()).isEqualTo(4);   // 제출한 값 그대로
        assertThat(reloaded.getLines().get(0).getAiCountedQty()).isEqualTo(3); // 대조용 AI 값
        assertThat(f.qtyOf(stock)).isEqualTo(5);                               // 매장 재고 그대로
    }

    @Test
    @DisplayName("영수증 첨부는 제출 전(작성 중)에는 안 되고, 이미 사진이 있으면 다시 붙일 수 없으며, 다른 매장은 볼 수 없다")
    void attachReceipt_guards() {
        StoreStock stock = f.storeStock(store, f.item("첨부막기", 10), 5, 10, null);
        Long sheetId = sheetWith(stock);

        assertThatThrownBy(() -> stockCountService.getSheetForAttach(employee.getId(), sheetId))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_INVALID_STATUS);

        submit(sheetId, 4);
        assertThatThrownBy(() -> stockCountService.getSheetForAttach(otherOwner.getId(), sheetId))
                .extracting("code").isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN);

        stockCountService.recordAttachedReceipt(sheetId, Map.of(), null, "/uploads/first.jpg");
        assertThatThrownBy(() -> stockCountService.recordAttachedReceipt(sheetId, Map.of(), null, "/uploads/second.jpg"))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_RECEIPT_EXISTS);
        assertThat(stockCountService.getSheet(employee.getId(), sheetId).getPhotoUrl()).isEqualTo("/uploads/first.jpg");
    }

    // ── 점주의 영수증 값 정정 ───────────────────────────────────────

    @Test
    @DisplayName("영수증 정정(승인 대기): 제출값만 영수증 값으로 바뀌고 정정 전 값·정정한 사람이 남으며, 승인하면 바뀐 값으로 반영된다")
    void correctToReceipt_submitted_thenApprove() {
        StoreStock stock = f.storeStock(store, f.item("정정대기", 10), 5, 10, null);
        Long sheetId = sheetWith(stock);
        submit(sheetId, 4);
        stockCountService.recordAttachedReceipt(sheetId, Map.of(1, new AiReading(3, true)), true, "/uploads/r.jpg");
        Long lineId = onlyLine(sheetId).getLineId();

        StockCountLineResponse corrected = stockCountService.correctLineToReceipt(sheetId, lineId, owner.getId()).getLines().get(0);

        assertThat(corrected.getCountedQty()).isEqualTo(3);
        assertThat(corrected.getCorrectedFromQty()).isEqualTo(4);
        assertThat(corrected.getCorrectedByName()).isEqualTo(owner.getName());
        assertThat(f.qtyOf(stock)).isEqualTo(5);                 // 승인 전이라 재고는 그대로

        stockCountService.approve(sheetId, owner.getId());
        assertThat(f.qtyOf(stock)).isEqualTo(3);                 // 정정한 값(3)으로 반영
    }

    @Test
    @DisplayName("영수증 정정(반영 완료): 차이만큼 매장 재고를 더 고치고 실사 이력을 남기며, 반영량도 함께 바뀐다")
    void correctToReceipt_applied_adjustsStock() {
        StoreStock stock = f.storeStock(store, f.item("정정반영", 10), 5, 10, null);
        Long sheetId = sheetWith(stock);
        submit(sheetId, 4);
        stockCountService.approve(sheetId, owner.getId());       // 5 → 4
        stockCountService.recordAttachedReceipt(sheetId, Map.of(1, new AiReading(6, true)), true, "/uploads/r.jpg");
        Long lineId = onlyLine(sheetId).getLineId();

        StockCountLineResponse corrected = stockCountService.correctLineToReceipt(sheetId, lineId, owner.getId()).getLines().get(0);

        assertThat(f.qtyOf(stock)).isEqualTo(6);                 // 4 + (6 - 4)
        assertThat(corrected.getCountedQty()).isEqualTo(6);
        assertThat(corrected.getCorrectedFromQty()).isEqualTo(4);
        assertThat(corrected.getAppliedDiff()).isEqualTo(1);     // -1 + 2
        f.tx.executeWithoutResult(t -> assertThat(historyRepository.findAllByStoreStock_Id(stock.getId()))
                .anySatisfy(h -> {
                    assertThat(h.getChangeQty()).isEqualTo(2);
                    assertThat(h.getMemo()).contains("영수증 정정", "제출 4", "영수증 6");
                }));
    }

    @Test
    @DisplayName("영수증 정정을 막는 경우: AI가 확실히 못 읽음 · 같은 값 · 두 번째 정정 · 다른 매장 점주 · 영수증 없음 — 아무것도 바뀌지 않는다")
    void correctToReceipt_guards() {
        StoreStock a = f.storeStock(store, f.item("정정막기A", 10), 5, 10, "A-01");
        StoreStock b = f.storeStock(store, f.item("정정막기B", 10), 5, 10, "A-02");
        StoreStock c = f.storeStock(store, f.item("정정막기C", 10), 5, 10, "A-03");
        Long sheetId = sheetWith(a, b, c);
        submit(sheetId, 4, 4, 4);

        // 영수증 없음
        Long anyLine = lineOf(sheetId, a).getLineId();
        assertThatThrownBy(() -> stockCountService.correctLineToReceipt(sheetId, anyLine, owner.getId()))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE);

        // a: 확실하지 않음, b: 제출값과 같음, c: 정정 가능
        Map<Integer, AiReading> readings = Map.of(
                lineOf(sheetId, a).getLineNo(), new AiReading(2, false),
                lineOf(sheetId, b).getLineNo(), new AiReading(4, true),
                lineOf(sheetId, c).getLineNo(), new AiReading(7, true));
        stockCountService.recordAttachedReceipt(sheetId, readings, true, "/uploads/r.jpg");

        assertThatThrownBy(() -> stockCountService.correctLineToReceipt(sheetId, lineOf(sheetId, a).getLineId(), owner.getId()))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE);
        assertThatThrownBy(() -> stockCountService.correctLineToReceipt(sheetId, lineOf(sheetId, b).getLineId(), owner.getId()))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE);
        assertThatThrownBy(() -> stockCountService.correctLineToReceipt(sheetId, lineOf(sheetId, c).getLineId(), otherOwner.getId()))
                .extracting("code").isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN);

        stockCountService.correctLineToReceipt(sheetId, lineOf(sheetId, c).getLineId(), owner.getId());
        assertThatThrownBy(() -> stockCountService.correctLineToReceipt(sheetId, lineOf(sheetId, c).getLineId(), owner.getId()))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE);

        assertThat(lineOf(sheetId, a).getCountedQty()).isEqualTo(4);
        assertThat(lineOf(sheetId, a).getCorrectedFromQty()).isNull();
        assertThat(lineOf(sheetId, b).getCorrectedFromQty()).isNull();
        assertThat(lineOf(sheetId, c).getCountedQty()).isEqualTo(7);
    }

    @Test
    @DisplayName("영수증 정정(반영 완료): 그사이 재고가 줄어 0보다 작아지면 막고, 재고·제출값·정정 기록 모두 그대로다")
    void correctToReceipt_applied_negative_nothingChanges() {
        StoreStock stock = f.storeStock(store, f.item("정정음수", 10), 5, 10, null);
        Long sheetId = sheetWith(stock);
        submit(sheetId, 4);
        stockCountService.approve(sheetId, owner.getId());       // 5 → 4
        f.tx.executeWithoutResult(t -> storeStockRepository.findById(stock.getId()).orElseThrow().decrease(3));   // 사용으로 1 남음
        stockCountService.recordAttachedReceipt(sheetId, Map.of(1, new AiReading(0, true)), true, "/uploads/r.jpg");
        Long lineId = onlyLine(sheetId).getLineId();

        assertThatThrownBy(() -> stockCountService.correctLineToReceipt(sheetId, lineId, owner.getId()))
                .extracting("code").isEqualTo(ErrorCode.STOCK_COUNT_NEGATIVE_RESULT);

        assertThat(f.qtyOf(stock)).isEqualTo(1);
        assertThat(onlyLine(sheetId).getCountedQty()).isEqualTo(4);
        assertThat(onlyLine(sheetId).getCorrectedFromQty()).isNull();
        assertThat(onlyLine(sheetId).getAppliedDiff()).isEqualTo(-1);
    }

    private StockCountLineResponse onlyLine(Long sheetId) {
        return stockCountService.getSheet(employee.getId(), sheetId).getLines().get(0);
    }

    private StockCountLineResponse lineOf(Long sheetId, StoreStock stock) {
        return stockCountService.getSheet(employee.getId(), sheetId).getLines().stream()
                .filter(l -> l.getStoreStockId().equals(stock.getId())).findFirst().orElseThrow();
    }

    // ── helpers ─────────────────────────────────────────────────────

    /** 이 테스트에서 만든 매장 재고만 오르도록, 매장에 다른 대상이 없는 상태에서 실사표를 만든다. */
    private Long sheetWith(StoreStock... stocks) {
        // 안전재고를 수량 이상으로 두었으므로 모두 저재고 대상이 된다.
        Long sheetId = stockCountService.createSheet(employee.getId(), false);
        f.sheetIds.add(sheetId);
        List<Long> expected = Arrays.stream(stocks).map(StoreStock::getId).toList();
        assertThat(stockCountService.getSheet(employee.getId(), sheetId).getLines())
                .extracting(StockCountLineResponse::getStoreStockId)
                .containsExactlyInAnyOrderElementsOf(expected);
        return sheetId;
    }

    /** counts는 실사표 줄 순서가 아니라 stocks 생성 순서(=storeStockId 순서)를 따른다. */
    private void submit(Long sheetId, Integer... counts) {
        List<StockCountLineResponse> lines = new ArrayList<>(stockCountService.getSheet(employee.getId(), sheetId).getLines());
        lines.sort((x, y) -> x.getStoreStockId().compareTo(y.getStoreStockId()));
        List<StockCountSubmitRequest.Line> body = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            body.add(new StockCountSubmitRequest.Line(lines.get(i).getLineId(), counts[i]));
        }
        stockCountService.submit(sheetId, employee.getId(), new StockCountSubmitRequest(body));
    }

    private StockCountStatus statusOf(Long sheetId) {
        return sheetRepository.findById(sheetId).orElseThrow().getStatus();
    }
}
