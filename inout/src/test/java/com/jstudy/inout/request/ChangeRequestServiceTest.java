package com.jstudy.inout.request;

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
import com.jstudy.inout.notification.repository.NotificationRepository;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ItemQuantity;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.request.dto.ChangeRequestDtos.Response;
import com.jstudy.inout.request.dto.ChangeRequestDtos.StatusRequest;
import com.jstudy.inout.request.dto.InboxFilter;
import com.jstudy.inout.request.dto.StoreRequestView;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.testsupport.StoreStockFixture;
import java.util.ArrayList;
import java.util.List;
import com.jstudy.inout.request.entity.RequestStep;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 수정 요청: 받는 쪽은 종류로 정해지고, 대상은 소속 매장 것만, 처리는 정해진 사람만 할 수 있다.
 */
@SpringBootTest
@ActiveProfiles("test")
class ChangeRequestServiceTest {

    private static final InboxFilter ALL = InboxFilter.builder().build();
    private static final InboxFilter OPEN = InboxFilter.builder().openOnly(true).build();

    @MockBean private MailComponent mailComponent;

    @Autowired private ChangeRequestService service;
    @Autowired private ChangeRequestRepository requestRepository;
    @Autowired private NotificationRepository notificationRepository;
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
    private User owner;
    private User employee;
    private User otherOwner;
    private User otherEmployee;
    private User admin;
    private StoreStock stock;
    private StoreStock otherStoresStock;
    private final List<Long> requestIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        f = new StoreStockFixture(tm, storeRepository, userRepository, categoryRepository, itemRepository,
                storeStockRepository, historyRepository, sheetRepository, orderRepository, orderDetailRepository,
                deliveryRepository);
        Store store = f.store("요청매장");
        Store otherStore = f.store("요청다른매장");
        owner = f.user(store, "req-owner");
        employee = f.user(store, "req-emp");
        otherOwner = f.user(otherStore, "req-other-owner");
        otherEmployee = f.user(otherStore, "req-other-emp");
        admin = f.user(null, "req-admin");
        stock = f.storeStock(store, f.item("요청상품", 10), 5, 1, null);
        otherStoresStock = f.storeStock(otherStore, f.item("남의상품", 10), 5, 1, null);
    }

    @AfterEach
    void tearDown() {
        f.tx.executeWithoutResult(t -> {
            requestRepository.deleteAllById(requestIds);
            for (User u : List.of(owner, employee, otherOwner, otherEmployee, admin)) {
                notificationRepository.deleteAll(notificationRepository.findAllByRecipientId(u.getId()));
            }
        });
        f.cleanUp();
    }

    @Test
    @DisplayName("재고 정정 요청은 같은 매장 점주의 받은 요청함에만 들어가고, 다른 매장 점주에게는 보이지 않는다")
    void stockCorrection_goesToOwnStoreOwner() {
        Long id = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.STOCK_CORRECTION,
                ChangeRequestRefType.STORE_STOCK, stock.getId());

        assertThat(service.getInbox(owner.getId(), ActorRole.OWNER, ALL, 0).getContent())
                .extracting(Response::getRequestId).contains(id);
        assertThat(service.getInbox(otherOwner.getId(), ActorRole.OWNER, ALL, 0).getContent())
                .extracting(Response::getRequestId).doesNotContain(id);
        Response detail = service.getDetail(owner.getId(), ActorRole.OWNER, id).request();
        assertThat(detail.getHandler()).isEqualTo(ChangeRequestCategory.Handler.OWNER);
        assertThat(detail.getRefLabel()).contains("요청상품");
        assertThat(detail.isCanHandle()).isTrue();
    }

    @Test
    @DisplayName("같은 매장 직원·점주는 서로의 요청을 이름과 함께 보지만, 연차·내 정보 요청은 본인과 점주만 본다")
    void storeRequests_sharedExceptPersonal() {
        User coworker = f.user(employee.getStore(), "req-coworker");
        Long shared = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.STOCK_CORRECTION, ChangeRequestRefType.STORE_STOCK, stock.getId());
        Long personal = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.PROFILE_CHANGE, ChangeRequestRefType.NONE, null);
        Long leave = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.LEAVE_CHANGE, ChangeRequestRefType.NONE, null);
        Long byOwner = create(owner, ActorRole.OWNER, ChangeRequestCategory.ITEM_INFO, ChangeRequestRefType.NONE, null);

        assertThat(storeIds(employee, ActorRole.EMPLOYEE, false)).containsExactly(byOwner, leave, personal, shared);
        assertThat(storeIds(employee, ActorRole.EMPLOYEE, true)).containsExactly(leave, personal, shared);
        assertThat(storeIds(owner, ActorRole.OWNER, false)).containsExactly(byOwner, leave, personal, shared);
        assertThat(storeIds(coworker, ActorRole.EMPLOYEE, false)).containsExactly(byOwner, shared);
        assertThat(storeIds(coworker, ActorRole.EMPLOYEE, true)).isEmpty();
        assertThat(storeIds(otherEmployee, ActorRole.EMPLOYEE, false)).isEmpty();
        assertThat(storeIds(otherOwner, ActorRole.OWNER, false)).isEmpty();
        assertThatThrownBy(() -> storeIds(admin, ActorRole.ADMIN, false)).extracting("code").isEqualTo(ErrorCode.FORBIDDEN);

        Response seen = service.getDetail(coworker.getId(), ActorRole.EMPLOYEE, shared).request();
        assertThat(seen.getRequesterName()).isEqualTo(employee.getName());
        assertThat(seen.isCanHandle()).isFalse();
        for (Long id : List.of(personal, leave)) {
            assertThatThrownBy(() -> service.getDetail(coworker.getId(), ActorRole.EMPLOYEE, id)).extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
        }
        assertThatThrownBy(() -> service.getDetail(otherEmployee.getId(), ActorRole.EMPLOYEE, shared)).extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.cancel(coworker.getId(), shared)).extracting("code").isEqualTo(ErrorCode.NOT_OWNER);
    }

    private List<Long> storeIds(User viewer, ActorRole role, boolean mineOnly) {
        return service.getStoreRequests(viewer.getId(), role, StoreRequestView.ALL, null, mineOnly, 0).getContent().stream().map(Response::getRequestId).toList();
    }

    @Test
    @DisplayName("다른 매장의 재고를 대상으로 요청하면 CROSS_STORE_FORBIDDEN이고 저장되지 않는다")
    void otherStoresTarget_forbidden() {
        long before = requestRepository.count();

        assertThatThrownBy(() -> create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.STOCK_CORRECTION,
                ChangeRequestRefType.STORE_STOCK, otherStoresStock.getId()))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN);
        assertThat(requestRepository.count()).isEqualTo(before);
    }

    @Test
    @DisplayName("점주 처리 요청은 다른 매장 점주·직원·본사가 처리할 수 없다")
    void ownerRequest_onlyOwnStoreOwnerHandles() {
        Long id = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.ORDER_CHANGE, ChangeRequestRefType.NONE, null);
        StatusRequest done = new StatusRequest(ChangeRequestStatus.DONE, "수정했습니다");

        assertThatThrownBy(() -> service.changeStatus(otherOwner.getId(), ActorRole.OWNER, id, done))
                .extracting("code").isEqualTo(ErrorCode.CROSS_STORE_FORBIDDEN);
        assertThatThrownBy(() -> service.changeStatus(employee.getId(), ActorRole.EMPLOYEE, id, done))
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
        assertThatThrownBy(() -> service.changeStatus(admin.getId(), ActorRole.ADMIN, id, done))
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);

        service.changeStatus(owner.getId(), ActorRole.OWNER, id, done);
        assertThat(service.getDetail(employee.getId(), ActorRole.EMPLOYEE, id).request().getStatus()).isEqualTo(ChangeRequestStatus.DONE);
    }

    @Test
    @DisplayName("반려는 사유가 필요하고, 끝난 요청은 다시 바꿀 수 없다")
    void reject_needsReason_andFinishedIsFinal() {
        Long id = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.LEAVE_CHANGE, ChangeRequestRefType.NONE, null);

        assertThatThrownBy(() -> service.changeStatus(owner.getId(), ActorRole.OWNER, id,
                new StatusRequest(ChangeRequestStatus.REJECTED, "  ")))
                .extracting("code").isEqualTo(ErrorCode.REJECT_REASON_REQUIRED);

        service.changeStatus(owner.getId(), ActorRole.OWNER, id, new StatusRequest(ChangeRequestStatus.REJECTED, "그날은 인원이 부족합니다"));
        assertThatThrownBy(() -> service.changeStatus(owner.getId(), ActorRole.OWNER, id,
                new StatusRequest(ChangeRequestStatus.DONE, null)))
                .extracting("code").isEqualTo(ErrorCode.ALREADY_PROCESSED);
    }

    @Test
    @DisplayName("배송 이상 신고는 본사가 처리하고, 처리 결과가 요청한 직원에게 알림으로 간다")
    void deliveryIssue_handledByHq_notifiesRequester() {
        OrderRequest order = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(f.item("배송상품", 10)), List.of(3));
        Long id = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.DELIVERY_ISSUE, ChangeRequestRefType.ORDER, order.getId());

        assertThat(service.getInbox(admin.getId(), ActorRole.ADMIN, OPEN, 0).getContent())
                .extracting(Response::getRequestId).contains(id);
        assertThatThrownBy(() -> service.changeStatus(owner.getId(), ActorRole.OWNER, id,
                new StatusRequest(ChangeRequestStatus.IN_PROGRESS, null)))
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);

        service.changeStatus(admin.getId(), ActorRole.ADMIN, id, new StatusRequest(ChangeRequestStatus.IN_PROGRESS, "재발송 준비 중"));

        assertThat(com.jstudy.inout.notification.NotificationAwait.inbox(notificationRepository, employee.getId(), 1))
                .anySatisfy(n -> assertThat(n.getLinkUrl()).isEqualTo("/emp/requests/" + id));
    }

    @Test
    @DisplayName("본사 [이상 신고]는 배송 이상만, 발주 한 건으로 걸러 보고, [매장 수정 요청]은 배송 이상을 뺀다")
    void adminInbox_filtersDeliveryIssuesByOrder() {
        OrderRequest orderA = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(f.item("신고상품A", 10)), List.of(1));
        OrderRequest orderB = f.shippedOrder(employee, DeliveryStatus.SHIPPING, List.of(f.item("신고상품B", 10)), List.of(1));
        Long issueA = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.DELIVERY_ISSUE, ChangeRequestRefType.ORDER, orderA.getId());
        Long issueB = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.DELIVERY_ISSUE, ChangeRequestRefType.ORDER, orderB.getId());
        Long itemInfo = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.ITEM_INFO, ChangeRequestRefType.NONE, null);

        assertThat(service.getInbox(admin.getId(), ActorRole.ADMIN, InboxFilter.builder()
                .category(ChangeRequestCategory.DELIVERY_ISSUE).orderId(orderA.getId()).build(), 0).getContent())
                .extracting(Response::getRequestId).containsExactly(issueA);
        assertThat(service.getInbox(admin.getId(), ActorRole.ADMIN, InboxFilter.builder()
                .category(ChangeRequestCategory.DELIVERY_ISSUE).build(), 0).getContent())
                .extracting(Response::getRequestId).contains(issueA, issueB).doesNotContain(itemInfo);
        assertThat(service.getInbox(admin.getId(), ActorRole.ADMIN, InboxFilter.builder()
                .excluded(ChangeRequestCategory.DELIVERY_ISSUE).build(), 0).getContent())
                .extracting(Response::getRequestId).contains(itemInfo).doesNotContain(issueA, issueB);
    }

    @Test
    @DisplayName("본사 받은 요청함: 매장·신고 종류·처리 안 된 것만으로 나눠 보고, 매장·종류별 건수도 같은 기준으로 센다")
    void adminInbox_splitsByStoreAndIssueType() {
        OrderRequest order = f.receivedOrder(employee, List.of(f.item("나눠볼상품", 10)), List.of(1));
        OrderRequest otherOrder = f.receivedOrder(otherEmployee, List.of(f.item("나눠볼상품2", 10)), List.of(1));
        Long storeId = employee.getStore().getId();
        Long otherStoreId = otherEmployee.getStore().getId();
        Long damaged = issue(employee, order, DeliveryIssueType.DAMAGED);
        Long done = issue(employee, order, DeliveryIssueType.DAMAGED);
        Long started = issue(employee, order, DeliveryIssueType.SHORTAGE);
        Long others = issue(otherEmployee, otherOrder, DeliveryIssueType.DAMAGED);
        Long itemInfo = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.ITEM_INFO, ChangeRequestRefType.NONE, null);
        // 점주가 처리하는 요청은 본사 목록에도 건수에도 없다
        create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.OTHER, ChangeRequestRefType.NONE, null);
        service.changeStatus(admin.getId(), ActorRole.ADMIN, done, new StatusRequest(ChangeRequestStatus.REJECTED, "파손이 아님"));
        service.changeStatus(admin.getId(), ActorRole.ADMIN, started, new StatusRequest(ChangeRequestStatus.IN_PROGRESS, null));

        assertThat(adminInbox(InboxFilter.builder().storeId(storeId).build()))
                .containsExactly(itemInfo, started, done, damaged);
        assertThat(adminInbox(InboxFilter.builder().storeId(storeId).openOnly(true).build()))
                .containsExactly(itemInfo, started, damaged);
        assertThat(adminInbox(InboxFilter.builder().storeId(storeId).issueType(DeliveryIssueType.DAMAGED).build()))
                .containsExactly(done, damaged);
        assertThat(adminInbox(InboxFilter.builder().storeId(otherStoreId).issueType(DeliveryIssueType.DAMAGED).build()))
                .containsExactly(others);

        assertThat(counts(storeId)).containsExactlyInAnyOrder(   // 전체, 처리 안 된 것
                tuple(ChangeRequestCategory.DELIVERY_ISSUE, DeliveryIssueType.DAMAGED, 2L, 1L),
                tuple(ChangeRequestCategory.DELIVERY_ISSUE, DeliveryIssueType.SHORTAGE, 1L, 1L),
                tuple(ChangeRequestCategory.ITEM_INFO, null, 1L, 1L));
        assertThat(counts(otherStoreId)).containsExactly(
                tuple(ChangeRequestCategory.DELIVERY_ISSUE, DeliveryIssueType.DAMAGED, 1L, 1L));
        assertThatThrownBy(() -> service.getInboxCounts(ActorRole.OWNER))
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("점주 받은 요청함: 매장 조건을 보내도 자기 매장 것만 나오고, 처리 안 된 것만 볼 수 있다")
    void ownerInbox_ignoresStoreFilter() {
        Long open = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.OTHER, ChangeRequestRefType.NONE, null);
        Long done = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.OTHER, ChangeRequestRefType.NONE, null);
        create(otherEmployee, ActorRole.EMPLOYEE, ChangeRequestCategory.OTHER, ChangeRequestRefType.NONE, null);
        service.changeStatus(owner.getId(), ActorRole.OWNER, done, new StatusRequest(ChangeRequestStatus.DONE, null));

        InboxFilter othersStore = InboxFilter.builder().storeId(otherEmployee.getStore().getId()).build();
        assertThat(service.getInbox(owner.getId(), ActorRole.OWNER, othersStore, 0).getContent())
                .extracting(Response::getRequestId).containsExactly(done, open);
        assertThat(service.getInbox(owner.getId(), ActorRole.OWNER, OPEN, 0).getContent())
                .extracting(Response::getRequestId).containsExactly(open);
    }

    private Long issue(User user, OrderRequest order, DeliveryIssueType type) {
        Long id = service.create(user.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(ChangeRequestCategory.DELIVERY_ISSUE).issueType(type)
                .refType(ChangeRequestRefType.ORDER).refId(order.getId())
                .items(firstItem(ChangeRequestRefType.ORDER, order.getId())).title("신고").content("내용").build(), null);
        requestIds.add(id);
        return id;
    }

    private List<Long> adminInbox(InboxFilter filter) {
        return service.getInbox(admin.getId(), ActorRole.ADMIN, filter, 0).getContent().stream()
                .map(Response::getRequestId).toList();
    }

    private List<Tuple> counts(Long storeId) {
        return service.getInboxCounts(ActorRole.ADMIN).stream().filter(c -> c.storeId().equals(storeId))
                .map(c -> tuple(c.category(), c.issueType(), c.total(), c.open())).toList();
    }

    @Test
    @DisplayName("배송 이상은 세부 종류(파손 등)를 저장하고, 고르지 않으면 '기타'로 받는다")
    void deliveryIssue_keepsIssueType_defaultsToOther() {
        OrderRequest order = f.receivedOrder(employee, List.of(f.item("파손상품", 10)), List.of(2));
        Long damaged = createWithIssue(ChangeRequestCategory.DELIVERY_ISSUE, ChangeRequestRefType.ORDER, order.getId(),
                DeliveryIssueType.DAMAGED);
        Long untyped = createWithIssue(ChangeRequestCategory.DELIVERY_ISSUE, ChangeRequestRefType.ORDER, order.getId(), null);

        assertThat(service.getInbox(admin.getId(), ActorRole.ADMIN, OPEN, 0).getContent())
                .filteredOn(r -> r.getRequestId().equals(damaged) || r.getRequestId().equals(untyped))
                .extracting(Response::getRequestId, Response::getIssueType, Response::getIssueTypeLabel)
                .containsExactlyInAnyOrder(
                        tuple(damaged, DeliveryIssueType.DAMAGED, "파손"),
                        tuple(untyped, DeliveryIssueType.OTHER, "기타"));
    }

    @Test
    @DisplayName("배송 이상이 아닌 요청은 세부 종류를 보내도 저장하지 않는다")
    void otherCategory_ignoresIssueType() {
        Long id = createWithIssue(ChangeRequestCategory.OTHER, ChangeRequestRefType.NONE, null, DeliveryIssueType.WRONG_ITEM);

        assertThat(service.getInbox(owner.getId(), ActorRole.OWNER, OPEN, 0).getContent())
                .filteredOn(r -> r.getRequestId().equals(id))
                .singleElement()
                .satisfies(r -> assertThat(r.getIssueType()).isNull());
    }

    @Test
    @DisplayName("직원의 예치금 충전 요청은 금액과 함께 같은 매장 점주에게 간다")
    void depositCharge_goesToOwnerWithAmount() {
        Long id = service.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(ChangeRequestCategory.DEPOSIT_CHARGE).amount(500_000L)
                .title("예치금 500,000원 충전 요청").content("발주 결제에 쓸 예치금이 부족합니다").build(), null);
        requestIds.add(id);

        assertThat(service.getInbox(owner.getId(), ActorRole.OWNER, OPEN, 0).getContent())
                .filteredOn(r -> r.getRequestId().equals(id))
                .singleElement()
                .satisfies(r -> {
                    assertThat(r.getAmount()).isEqualTo(500_000L);
                    assertThat(r.getHandler()).isEqualTo(ChangeRequestCategory.Handler.OWNER);
                });
    }

    @Test
    @DisplayName("충전 요청과 수정 요청은 서로의 목록·건수에 섞이지 않고, 충전 요청은 끝날 때까지 '요청'에 있다")
    void depositList_separateFromRequests() {
        User coworker = f.user(employee.getStore(), "req-coworker");
        Long fix = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.STOCK_CORRECTION, ChangeRequestRefType.STORE_STOCK, stock.getId());
        Long waiting = charge(employee);
        Long rejected = charge(coworker);
        service.changeStatus(owner.getId(), ActorRole.OWNER, waiting, new StatusRequest(ChangeRequestStatus.IN_PROGRESS, null));
        service.changeStatus(owner.getId(), ActorRole.OWNER, rejected, new StatusRequest(ChangeRequestStatus.REJECTED, "잔액이 충분합니다"));

        assertThat(storeIds(employee, ActorRole.EMPLOYEE, false)).containsExactly(fix);
        assertThat(deposits(employee, null, false)).extracting(Response::getRequestId).containsExactly(rejected, waiting);
        assertThat(deposits(employee, null, false)).extracting(Response::isMine).containsExactly(false, true);
        assertThat(deposits(employee, null, true)).extracting(Response::getRequestId).containsExactly(waiting);
        assertThat(deposits(employee, RequestStep.REQUESTED, false)).extracting(Response::getRequestId).containsExactly(waiting);
        assertThat(deposits(employee, RequestStep.FINISHED, false)).extracting(Response::getRequestId).containsExactly(rejected);
        assertThat(deposits(otherEmployee, null, false)).isEmpty();
        assertThat(service.getStoreRequestCounts(employee.getId(), ActorRole.EMPLOYEE, StoreRequestView.DEPOSIT, false))
                .containsEntry(RequestStep.REQUESTED, 1L).containsEntry(RequestStep.FINISHED, 1L);
        assertThat(service.getStoreRequestCounts(employee.getId(), ActorRole.EMPLOYEE, StoreRequestView.ALL, false))
                .containsEntry(RequestStep.REQUESTED, 1L).containsEntry(RequestStep.FINISHED, 0L);
    }

    @Test
    @DisplayName("매장 목록은 점주에게 보낸 것 / 본사로 보낸 것(직원 / 점주)으로 나뉘고 건수도 같은 기준이다")
    void storeViews_splitByReceiverAndSender() {
        User coworker = f.user(employee.getStore(), "req-coworker");
        Long toOwner = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.STOCK_CORRECTION, ChangeRequestRefType.STORE_STOCK, stock.getId());
        Long personal = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.PROFILE_CHANGE, ChangeRequestRefType.NONE, null);
        Long byEmployee = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.ITEM_INFO, ChangeRequestRefType.NONE, null);
        Long byCoworker = create(coworker, ActorRole.EMPLOYEE, ChangeRequestCategory.ITEM_INFO, ChangeRequestRefType.NONE, null);
        Long byOwner = create(owner, ActorRole.OWNER, ChangeRequestCategory.ITEM_INFO, ChangeRequestRefType.NONE, null);
        charge(employee);

        assertView(employee, ActorRole.EMPLOYEE, StoreRequestView.TO_OWNER, false, personal, toOwner);
        assertView(employee, ActorRole.EMPLOYEE, StoreRequestView.TO_HQ, false, byOwner, byCoworker, byEmployee);
        assertView(employee, ActorRole.EMPLOYEE, StoreRequestView.TO_HQ, true, byEmployee);
        assertView(coworker, ActorRole.EMPLOYEE, StoreRequestView.TO_OWNER, false, toOwner);
        assertView(owner, ActorRole.OWNER, StoreRequestView.TO_HQ_BY_EMPLOYEE, false, byCoworker, byEmployee);
        assertView(owner, ActorRole.OWNER, StoreRequestView.TO_HQ_BY_OWNER, false, byOwner);
        assertView(otherOwner, ActorRole.OWNER, StoreRequestView.TO_HQ_BY_EMPLOYEE, false);
        assertView(otherOwner, ActorRole.OWNER, StoreRequestView.TO_HQ_BY_OWNER, false);
    }

    @Test
    @DisplayName("보낸 수정 요청은 보낸 사람만, 받는 쪽이 처리를 시작하기 전에만 취소한다 (상세의 mine으로 버튼을 보인다)")
    void cancel_onlyRequesterBeforeHandling() {
        Long byEmployee = create(employee, ActorRole.EMPLOYEE, ChangeRequestCategory.ITEM_INFO, ChangeRequestRefType.NONE, null);
        Long byOwner = create(owner, ActorRole.OWNER, ChangeRequestCategory.ITEM_INFO, ChangeRequestRefType.NONE, null);

        assertThat(service.getDetail(employee.getId(), ActorRole.EMPLOYEE, byEmployee).request().isMine()).isTrue();
        assertThat(service.getDetail(owner.getId(), ActorRole.OWNER, byEmployee).request().isMine()).isFalse();
        assertThat(service.getDetail(admin.getId(), ActorRole.ADMIN, byEmployee).request().isMine()).isFalse();
        assertThatThrownBy(() -> service.cancel(owner.getId(), byEmployee)).extracting("code").isEqualTo(ErrorCode.NOT_OWNER);

        service.cancel(owner.getId(), byOwner);
        assertThat(service.getDetail(owner.getId(), ActorRole.OWNER, byOwner).request().getStatus()).isEqualTo(ChangeRequestStatus.CANCELLED);
        assertThatThrownBy(() -> service.changeStatus(admin.getId(), ActorRole.ADMIN, byOwner, new StatusRequest(ChangeRequestStatus.DONE, null)))
                .isInstanceOf(InoutException.class);

        service.changeStatus(admin.getId(), ActorRole.ADMIN, byEmployee, new StatusRequest(ChangeRequestStatus.IN_PROGRESS, null));
        assertThatThrownBy(() -> service.cancel(employee.getId(), byEmployee)).extracting("code").isEqualTo(ErrorCode.INVALID_REQUEST_STATUS);
    }

    private void assertView(User viewer, ActorRole role, StoreRequestView view, boolean mineOnly, Long... ids) {
        assertThat(service.getStoreRequests(viewer.getId(), role, view, null, mineOnly, 0).getContent())
                .as(view.name()).extracting(Response::getRequestId).containsExactly(ids);
        assertThat(service.getStoreRequestCounts(viewer.getId(), role, view, mineOnly).values().stream().mapToLong(Long::longValue).sum())
                .as(view.name()).isEqualTo(ids.length);
    }

    private Long charge(User from) {
        Long id = service.create(from.getId(), ActorRole.EMPLOYEE, CreateRequest.builder().category(ChangeRequestCategory.DEPOSIT_CHARGE)
                .amount(100_000L).refType(ChangeRequestRefType.NONE).title("충전").content("부족").build(), null);
        requestIds.add(id);
        return id;
    }

    private List<Response> deposits(User viewer, RequestStep step, boolean mineOnly) {
        return service.getStoreRequests(viewer.getId(), ActorRole.EMPLOYEE, StoreRequestView.DEPOSIT, step, mineOnly, 0).getContent();
    }

    @Test
    @DisplayName("예치금 충전 요청은 금액이 없거나 1억 원을 넘으면 INVALID_AMOUNT이고 저장되지 않는다")
    void depositCharge_requiresValidAmount() {
        for (Long amount : new Long[] {null, 0L, 100_000_001L}) {
            assertThatThrownBy(() -> service.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                    .category(ChangeRequestCategory.DEPOSIT_CHARGE).amount(amount)
                    .title("충전 요청").content("내용").build(), null))
                    .as("금액 %s", amount)
                    .extracting("code").isEqualTo(ErrorCode.INVALID_AMOUNT);
        }
    }

    @Test
    @DisplayName("점주는 예치금 충전 요청을 만들 수 없다 (점주는 예치금 화면에서 본사에 직접 신청한다)")
    void owner_cannotCreateDepositCharge() {
        assertThatThrownBy(() -> service.create(owner.getId(), ActorRole.OWNER, CreateRequest.builder()
                .category(ChangeRequestCategory.DEPOSIT_CHARGE).amount(100_000L)
                .title("충전 요청").content("내용").build(), null))
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    @DisplayName("점주는 매장 안 일(점주 처리 종류)로 요청을 만들 수 없다")
    void owner_cannotCreateOwnerHandledRequest() {
        assertThatThrownBy(() -> create(owner, ActorRole.OWNER, ChangeRequestCategory.STOCK_CORRECTION,
                ChangeRequestRefType.NONE, null))
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
    }

    /** 발주의 첫 품목 1개 (수량 부족·파손 신고에 필요하다) */
    private List<ItemQuantity> firstItem(ChangeRequestRefType refType, Long orderId) {
        return refType != ChangeRequestRefType.ORDER ? List.of() : List.of(new ItemQuantity(
                orderDetailRepository.findApprovedWithItemByOrderIds(List.of(orderId)).get(0).getOrderDetailId(), 1));
    }

    private Long createWithIssue(ChangeRequestCategory category, ChangeRequestRefType refType, Long refId,
                                 DeliveryIssueType issueType) {
        Long id = service.create(employee.getId(), ActorRole.EMPLOYEE, CreateRequest.builder()
                .category(category).issueType(issueType).refType(refType).refId(refId).items(firstItem(refType, refId))
                .title("테스트 요청").content("내용").build(), null);
        requestIds.add(id);
        return id;
    }

    private Long create(User user, ActorRole role, ChangeRequestCategory category, ChangeRequestRefType refType, Long refId) {
        Long id = service.create(user.getId(), role, CreateRequest.builder()
                .category(category).refType(refType).refId(refId)
                .title("테스트 요청").content("내용").build(), null);
        requestIds.add(id);
        return id;
    }
}
