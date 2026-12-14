package com.jstudy.inout.request.service;

import com.jstudy.inout.request.dto.ChangeRequestDtos.ItemOption;
import com.jstudy.inout.request.dto.ChangeRequestDtos.WrongDelivery;
import com.jstudy.inout.request.dto.ChangeRequestDtos.WrongItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.WrongLine;
import com.jstudy.inout.stock.repository.ItemRepository;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.repository.AnnualLeaveRepository;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.common.auth.util.UserDisplayNames;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.Detail;
import com.jstudy.inout.request.dto.ChangeRequestDtos.IssueLine;
import com.jstudy.inout.request.dto.StoreRequestFilter;
import com.jstudy.inout.request.dto.StoreRequestView;
import com.jstudy.inout.request.entity.RequestStep;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.request.dto.ChangeRequestDtos.IssueOrder;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.LogLine;
import com.jstudy.inout.request.entity.ChangeRequestItem;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.request.dto.ChangeRequestDtos.Response;
import com.jstudy.inout.request.dto.ChangeRequestDtos.StatusRequest;
import com.jstudy.inout.request.dto.InboxCount;
import com.jstudy.inout.request.dto.InboxFilter;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestCategory.Handler;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import com.jstudy.inout.stock.service.ImageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 현장 수정 요청.
 * - 받는 쪽(점주/본사)은 요청 종류로 서버가 정한다.
 * - 요청 대상(발주·매장 재고·연차)은 요청한 사람의 소속 매장 것이어야 한다.
 * - 여기서는 상태만 바꾼다. 발주의 수량 부족·파손은 DeliveryIssueService가, 점주가 받은 요청은 OwnerResolveService가
 *   데이터까지 고치면서 요청을 완료한다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class ChangeRequestService {

    private static final int PAGE_SIZE = 20;
    private static final long MAX_PHOTO_BYTES = 10L * 1024 * 1024;
    /** 예치금 충전 요청 한 번에 적을 수 있는 최대 금액 (1억 원) */
    private static final long MAX_DEPOSIT_REQUEST = 100_000_000L;

    private final ChangeRequestRepository requestRepository;
    private final UserRepository userRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final StoreStockRepository storeStockRepository;
    private final AnnualLeaveRepository annualLeaveRepository;
    private final ImageService imageService;
    private final OrderDetailRepository orderDetailRepository;
    private final DeliveryRepository deliveryRepository;
    private final ItemRepository itemRepository;
    private final ChangeRequestNotices notices;

    @Transactional
    public Long create(Long userId, ActorRole role, CreateRequest req, MultipartFile photo) {
        User user = loadUser(userId);
        if (user.getStore() == null || role == ActorRole.ADMIN) {
            throw new InoutException(ErrorCode.STORE_REQUIRED, "매장 소속 직원·점주만 수정 요청을 남길 수 있습니다.");
        }
        if (role == ActorRole.OWNER && req.getCategory().getHandler() == Handler.OWNER) {
            throw new InoutException(ErrorCode.FORBIDDEN, "점주는 본사에 보내는 요청(배송 이상·상품 정보 오류)만 남길 수 있습니다. 매장 일은 직접 처리해 주세요.");
        }
        if (req.getCategory() == ChangeRequestCategory.DEPOSIT_CHARGE) {
            validateDepositAmount(req.getAmount());
        }
        Long storeId = user.getStore().getId();
        ChangeRequestRefType refType = req.getRefType() == null ? ChangeRequestRefType.NONE : req.getRefType();
        String refLabel = resolveRefLabel(storeId, refType, req.getRefId());
        if (refType == ChangeRequestRefType.LEAVE) {
            assertOwnLeave(userId, req.getRefId());
        }

        boolean stockIssue = req.getCategory() == ChangeRequestCategory.DELIVERY_ISSUE && refType == ChangeRequestRefType.ORDER
                && req.getIssueType() != null && req.getIssueType().changesStock();
        Map<OrderDetail, Integer> items = stockIssue ? reportedItems(req) : Map.of();
        Map<Item, Integer> wrongItems = stockIssue && req.getIssueType() == DeliveryIssueType.WRONG_ITEM ? reportedWrongItems(req) : Map.of();
        if (stockIssue) {
            assertReceived(req.getRefId());
        }
        String photoUrl = uploadPhoto(photo);

        ChangeRequest request = ChangeRequest.builder()
                .store(user.getStore())
                .requester(user)
                .requestedByOwner(role == ActorRole.OWNER)
                .category(req.getCategory())
                .issueType(req.getIssueType())
                .amount(req.getAmount())
                .refType(refType)
                .refId(refType == ChangeRequestRefType.NONE ? null : req.getRefId())
                .refLabel(refLabel)
                .title(req.getTitle().trim())
                .content(req.getContent().trim())
                .photoUrl(photoUrl)
                .build();
        items.forEach(request::addItem);
        wrongItems.forEach(request::addWrongItem);
        return saveAndNotify(request);
    }

    /** 수령 확인하면서 남기는 이상 신고. 수량은 ReceiptIssueService가 이미 검사했다 */
    Long createFromReceipt(User user, ActorRole role, OrderRequest order, DeliveryIssueType type, Map<OrderDetail, Integer> items,
                           Map<Item, Integer> wrongItems, String content, String photoUrl) {
        String label = "발주 #" + order.getId();
        ChangeRequest request = ChangeRequest.builder()
                .store(user.getStore())
                .requester(user)
                .requestedByOwner(role == ActorRole.OWNER)
                .category(ChangeRequestCategory.DELIVERY_ISSUE)
                .issueType(type)
                .refType(ChangeRequestRefType.ORDER)
                .refId(order.getId())
                .refLabel(label)
                .title(label + " " + type.getLabel())
                .content(content)
                .photoUrl(photoUrl)
                .build();
        items.forEach(request::addItem);
        wrongItems.forEach(request::addWrongItem);
        return saveAndNotify(request);
    }

    private Long saveAndNotify(ChangeRequest request) {
        ChangeRequest saved = requestRepository.save(request);
        String kind = saved.getIssueType() == null
                ? saved.getCategory().getLabel()
                : saved.getCategory().getLabel() + " · " + saved.getIssueType().getLabel();
        User user = saved.getRequester();
        String title = "[" + kind + "] " + user.getName() + " 님의 요청이 도착했습니다";
        notices.toHandler(NotificationType.CHANGE_REQUEST_CREATED, saved, title, user.getId());
        log.info("[수정 요청] 생성: id={}, storeId={}, category={}", saved.getId(), saved.getStore().getId(), saved.getCategory());
        return saved.getId();
    }

    /** 올린 사진의 주소 (사진이 없으면 null) */
    String uploadPhoto(MultipartFile photo) {
        if (photo == null || photo.isEmpty()) {
            return null;
        }
        if (photo.getSize() > MAX_PHOTO_BYTES) {
            throw new InoutException(ErrorCode.FILE_TOO_LARGE);
        }
        return imageService.uploadImage(photo);
    }

    /**
     * 수량으로 처리하는 신고는 수령 확인이 있어야 본사가 처리할 수 있다. 아직 받을 수 있는 배송이면 [수령 확인]에서 함께 신고하게 한다.
     * 14일이 지나 매장이 받을 수 없는 배송은 신고를 받아 두고 본사가 대신 수령 처리한다.
     */
    private void assertReceived(Long orderId) {
        deliveryRepository.findByOrderRequest_Id(orderId).filter(d -> !d.isReceived()).ifPresent(d -> {
            if (d.getStatus() == DeliveryStatus.READY) {
                throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "아직 출발하지 않은 배송은 신고할 수 없습니다.");
            }
            if (d.awaitsStoreReceipt(LocalDateTime.now())) {
                throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS,
                        "아직 수령 확인하지 않은 배송입니다. [수령 확인]에서 받은 수량을 적으면서 함께 신고해 주세요.");
            }
        });
    }

    /** 오배송에서 고를 본사 상품 (이름순) */
    public List<ItemOption> getItemOptions() {
        return itemRepository.findAllByDeletedFalse().stream().sorted(Comparator.comparing(Item::getName))
                .map(i -> new ItemOption(i.getItemId(), i.getName(), i.getUnitDescription())).toList();
    }

    /** 오배송 신고면 어떤 상품이 몇 개 왔는지 있어야 한다 */
    private Map<Item, Integer> reportedWrongItems(CreateRequest req) {
        if (req.getWrongItems() == null || req.getWrongItems().isEmpty()) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "잘못 온 상품과 수량을 골라 주세요.");
        }
        return wrongItemsOf(req.getWrongItems());
    }

    /** 잘못 온 상품과 수량: 본사 상품을 한 번씩만, 1개 이상 */
    Map<Item, Integer> wrongItemsOf(List<WrongItemQuantity> lines) {
        Map<Item, Integer> items = new LinkedHashMap<>();
        for (WrongItemQuantity line : lines) {
            Item item = itemRepository.findByItemIdAndDeletedFalse(line.itemId())
                    .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));
            if (line.quantity() < 1 || items.put(item, line.quantity()) != null) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "잘못 온 상품은 한 번씩만, 1개 이상으로 입력해 주세요.");
            }
        }
        return items;
    }

    /** 수량 부족·파손 신고면 어느 품목이 몇 개인지 있어야 한다 (오배송은 남는 물건만 왔을 수 있어 없어도 된다). 그 발주에서 보낸 품목만, 1 ~ 발주 수량 */
    private Map<OrderDetail, Integer> reportedItems(CreateRequest req) {
        if (req.getItems() == null || req.getItems().isEmpty()) {
            if (req.getIssueType() == DeliveryIssueType.WRONG_ITEM) {
                return Map.of();
            }
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "덜 왔거나 파손된 품목과 수량을 골라 주세요.");
        }
        Map<Long, OrderDetail> sent = orderDetailRepository.findApprovedWithItemByOrderIds(List.of(req.getRefId())).stream()
                .collect(Collectors.toMap(OrderDetail::getOrderDetailId, Function.identity()));
        Map<OrderDetail, Integer> items = new LinkedHashMap<>();
        for (ItemQuantity line : req.getItems()) {
            OrderDetail od = sent.get(line.orderDetailId());
            if (od == null || items.containsKey(od)) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "이 발주에서 보낸 품목을 한 번씩만 골라 주세요.");
            }
            if (line.quantity() < 1 || line.quantity() > od.getRequestQuantity()) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY,
                        "[" + od.getItem().getName() + "] 수량은 1 ~ " + od.getRequestQuantity() + "개로 입력해 주세요.");
            }
            items.put(od, line.quantity());
        }
        return items;
    }

    /** 대상이 요청한 사람의 매장 것인지 확인하고, 목록에 보여 줄 이름을 만든다. */
    String resolveRefLabel(Long storeId, ChangeRequestRefType refType, Long refId) {
        if (refType == ChangeRequestRefType.NONE) {
            return null;
        }
        if (refId == null) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_TARGET);
        }
        switch (refType) {
            case ORDER -> {
                OrderRequest order = orderRequestRepository.findById(refId)
                        .orElseThrow(() -> new InoutException(ErrorCode.INVALID_REQUEST_TARGET));
                User requester = order.getRequestUser();
                assertStore(storeId, requester.getStore() == null ? null : requester.getStore().getId());
                return "발주 #" + order.getId();
            }
            case STORE_STOCK -> {
                StoreStock stock = storeStockRepository.findById(refId)
                        .orElseThrow(() -> new InoutException(ErrorCode.INVALID_REQUEST_TARGET));
                assertStore(storeId, stock.getStore().getId());
                return stock.getItem().getName();
            }
            case LEAVE -> {
                AnnualLeave leave = annualLeaveRepository.findByIdWithUser(refId)
                        .orElseThrow(() -> new InoutException(ErrorCode.INVALID_REQUEST_TARGET));
                User owner = leave.getUser();
                assertStore(storeId, owner.getStore() == null ? null : owner.getStore().getId());
                return "연차 " + leave.getStartDate() + " ~ " + leave.getEndDate();
            }
            default -> {
                return null;
            }
        }
    }

    private void assertOwnLeave(Long userId, Long leaveId) {
        annualLeaveRepository.findByIdWithUser(leaveId).filter(l -> l.getUser().getId().equals(userId))
                .orElseThrow(() -> new InoutException(ErrorCode.NOT_OWNER, "본인의 연차만 변경·취소를 요청할 수 있습니다."));
    }

    // ── 조회 ─────────────────────────────────────────────────────────

    /** 매장이 보낸 요청: 같은 매장 직원·점주가 함께 본다. 다른 직원의 개인적인 요청은 점주만. 어느 목록인지는 view로 고른다 */
    public Page<Response> getStoreRequests(Long userId, ActorRole role, StoreRequestView view, RequestStep step, boolean mineOnly, int page) {
        return requestRepository.findStoreRequests(storeFilter(userId, role, view, step, mineOnly), PageRequest.of(Math.max(page, 0), PAGE_SIZE))
                .map(r -> Response.from(r, false, r.getRequester().getId().equals(userId)));
    }

    /** 매장이 보낸 요청의 단계별 건수 */
    public Map<RequestStep, Long> getStoreRequestCounts(Long userId, ActorRole role, StoreRequestView view, boolean mineOnly) {
        StoreRequestFilter filter = storeFilter(userId, role, view, null, mineOnly);
        Map<RequestStep, Long> counts = new EnumMap<>(RequestStep.class);
        for (RequestStep step : RequestStep.values()) {
            counts.put(step, requestRepository.countStoreRequests(filter.with(step)));
        }
        return counts;
    }

    private StoreRequestFilter storeFilter(Long userId, ActorRole role, StoreRequestView view, RequestStep step, boolean mineOnly) {
        if (role == ActorRole.ADMIN) {
            throw new InoutException(ErrorCode.FORBIDDEN);
        }
        Store store = loadUser(userId).getStore();
        return new StoreRequestFilter(userId, store == null ? null : store.getId(), role == ActorRole.OWNER, mineOnly, view, step);
    }

    /** 받은 요청함: 점주는 소속 매장의 점주 처리 요청, 본사는 모든 매장의 본사 처리 요청을 조건에 맞춰 본다 */
    public Page<Response> getInbox(Long userId, ActorRole role, InboxFilter filter, int page) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), PAGE_SIZE);
        if (role == ActorRole.ADMIN) {
            return requestRepository.findHqInbox(filter, pageable).map(r -> Response.from(r, true));
        }
        if (role == ActorRole.OWNER) {
            User owner = loadUser(userId);
            if (owner.getStore() == null) {
                throw new InoutException(ErrorCode.STORE_REQUIRED);
            }
            return requestRepository.findStoreInbox(owner.getStore().getId(), Handler.OWNER, filter.statuses(),
                            filter.category(), filter.excluded(), pageable)
                    .map(r -> Response.from(r, true));
        }
        throw new InoutException(ErrorCode.FORBIDDEN);
    }

    /** 본사 받은 요청함을 매장·종류로 나눠 볼 때 쓰는 건수 */
    public List<InboxCount> getInboxCounts(ActorRole role) {
        if (role != ActorRole.ADMIN) {
            throw new InoutException(ErrorCode.FORBIDDEN);
        }
        return requestRepository.countHqInbox();
    }

    public Detail getDetail(Long userId, ActorRole role, Long requestId) {
        ChangeRequest r = requestRepository.findById(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        User user = loadUser(userId);
        if (!canView(user, role, r)) {
            throw new InoutException(ErrorCode.FORBIDDEN);
        }
        return new Detail(Response.from(r, canHandle(user, role, r), r.getRequester().getId().equals(userId)), toIssueOrder(r, role == ActorRole.ADMIN), r.isStockIssue(), r.isConfirmed(),
                toWrongDelivery(r, role, isRequesterOrOwner(user, role, r)),
                r.getLogs().stream().map(l -> new LogLine(UserDisplayNames.displayName(l.getActor()), l.getMessage(), l.getCreatedAt())).toList());
    }

    private static WrongDelivery toWrongDelivery(ChangeRequest r, ActorRole role, boolean canSend) {
        if (r.getIssueType() != DeliveryIssueType.WRONG_ITEM) {
            return null;
        }
        return new WrongDelivery(r.getWrongItems().stream().map(w -> {
            Item item = w.getItem();
            return new WrongLine(item.getItemId(), item.getName(), item.getImageUrl(), item.getUnitDescription(),
                    w.getQuantity(), w.getConfirmedQuantity(), w.getRestockedQuantity(), role == ActorRole.ADMIN ? item.getCurrentStock() : null);
        }).toList(), r.getReturnSentAt(), r.getReturnNote(), canSend && r.isWaitingReturn() && r.getReturnSentAt() == null);
    }

    /** 가리키는 발주의 배송 상태와 보낸 품목. 재고 수량은 처리하는 본사에만 보여 준다 */
    private IssueOrder toIssueOrder(ChangeRequest r, boolean withStock) {
        OrderRequest order = r.getRefType() != ChangeRequestRefType.ORDER ? null : orderRequestRepository.findById(r.getRefId()).orElse(null);
        if (order == null) {
            return null;
        }
        Delivery d = deliveryRepository.findByOrderRequest_Id(order.getId()).orElse(null);
        Map<Long, ChangeRequestItem> reported = r.getItems().stream()
                .collect(Collectors.toMap(i -> i.getOrderDetail().getOrderDetailId(), Function.identity()));
        Map<Long, Integer> storeStocks = !withStock ? Map.of() : storeStockRepository.findAllByStoreWithItem(r.getStore().getId()).stream()
                .collect(Collectors.toMap(s -> s.getItem().getItemId(), StoreStock::getQuantity));
        return IssueOrder.builder()
                .orderId(order.getId())
                .requestDate(order.getRequestDate())
                .requestUserName(UserDisplayNames.displayName(order.getRequestUser()))
                .deliveryStatus(d == null ? null : d.getStatus())
                .receivedAt(d == null ? null : d.getReceivedAt())
                .receiptPending(d != null && d.awaitsStoreReceipt(LocalDateTime.now()))
                .receivedByName(d == null || d.getReceivedBy() == null ? null : UserDisplayNames.displayName(d.getReceivedBy()))
                .resendShippedAt(d == null ? null : d.getResendShippedAt())
                .lines(orderDetailRepository.findApprovedWithItemByOrderIds(List.of(order.getId())).stream()
                        .map(od -> toIssueLine(od, reported.get(od.getOrderDetailId()), withStock, storeStocks))
                        .toList())
                .build();
    }

    private static IssueLine toIssueLine(OrderDetail od, ChangeRequestItem reported, boolean withStock, Map<Long, Integer> storeStocks) {
        Item item = od.getItem();
        IssueLine.IssueLineBuilder line = IssueLine.builder()
                .orderDetailId(od.getOrderDetailId())
                .itemId(item.getItemId())
                .itemName(item.getName())
                .imageUrl(item.getImageUrl())
                .unitDescription(item.getUnitDescription())
                .unitPrice(od.getItemPriceSnapshot())
                .orderedQty(od.getRequestQuantity())
                .receivedQty(od.getReceivedQuantity())
                .resendPendingQty(od.resendPending())
                .refundedQty(od.refunded())
                .damagedQty(od.damaged())
                .remainingShortQty(od.remainingShortage())
                .unaccountedQty(od.unaccounted())
                .hqStock(withStock ? item.getCurrentStock() : null)
                .storeStock(storeStocks.get(item.getItemId()));
        if (reported != null) {
            line.reportedQty(reported.getQuantity())
                    .confirmedQty(reported.getConfirmedQuantity())
                    .storeStockLabel(reported.getStoreStock() == null ? null : reported.getStoreStock().getLabel())
                    .backToHq(reported.getBackToHq());
        }
        return line.build();
    }

    // ── 처리 ─────────────────────────────────────────────────────────

    @Transactional
    public void changeStatus(Long userId, ActorRole role, Long requestId, StatusRequest req) {
        ChangeRequest r = requestRepository.findByIdWithLock(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        User handler = requireHandler(userId, role, r);
        r.changeStatus(handler, req.getStatus(), req.getMessage());
        notices.statusToRequester(r, userId);
        log.info("[수정 요청] 상태 변경: id={}, status={}, by={}", requestId, r.getStatus(), userId);
    }

    /** 이 요청을 처리할 수 있는 사람인지 확인한다 */
    User requireHandler(Long userId, ActorRole role, ChangeRequest r) {
        User handler = loadUser(userId);
        if (!canHandle(handler, role, r)) {
            throw new InoutException(r.getHandler() == Handler.OWNER && role == ActorRole.OWNER
                    ? ErrorCode.CROSS_STORE_FORBIDDEN : ErrorCode.FORBIDDEN);
        }
        return handler;
    }

    /** 매장이 잘못 온 상품을 본사로 보냈다고 알린다. 요청한 본인이나 같은 매장 점주만. 재고는 본사가 받을 때 바뀐다 */
    @Transactional
    public void sendReturn(Long userId, ActorRole role, Long requestId, String note) {
        ChangeRequest r = requestRepository.findByIdWithLock(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        User user = loadUser(userId);
        if (!sameStore(user, r) || !isRequesterOrOwner(user, role, r)) {
            throw new InoutException(ErrorCode.FORBIDDEN);
        }
        r.sendReturn(user, note);
        notices.toHandler(NotificationType.CHANGE_REQUEST_UPDATED, r,
                "[오배송] " + r.getStore().getName() + "에서 잘못 온 상품을 본사로 보냈습니다", userId);
        log.info("[배송 이상] 반품 발송: requestId={}, by={}", requestId, userId);
    }

    /**
     * 요청한 본인이 취소한다 ('접수' 상태에서만). 받는 쪽(점주·본사)에게 취소됐다고 알린다.
     * 점주가 같은 요청으로 본사에 충전을 신청하는 것과 겹치지 않게 행을 잠그고 상태를 확인한다.
     */
    @Transactional
    public void cancel(Long userId, Long requestId) {
        ChangeRequest r = requestRepository.findByIdWithLock(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        User user = loadUser(userId);
        r.cancelByRequester(user);
        String title = "[" + r.getCategory().getLabel() + "] " + user.getName() + " 님이 요청을 취소했습니다";
        notices.toHandler(NotificationType.CHANGE_REQUEST_UPDATED, r, title, userId);
        log.info("[수정 요청] 요청자 취소: id={}, by={}", requestId, userId);
    }

    /**
     * 점주가 직원의 예치금 충전 요청을 보고 본사에 충전을 신청했을 때 부른다.
     * 같은 매장의 아직 끝나지 않은 예치금 충전 요청인지 확인하고, 접수 상태면 '처리 중'으로 바꿔 직원에게 알린다.
     */
    @Transactional
    public void markDepositChargeRequested(Long ownerId, Long requestId, long amount) {
        ChangeRequest r = requestRepository.findByIdWithLock(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        User owner = loadUser(ownerId);
        checkLinkableDepositCharge(owner, r);
        if (r.getStatus() == ChangeRequestStatus.REQUESTED) {
            r.changeStatus(owner, ChangeRequestStatus.IN_PROGRESS,
                    "점주가 본사에 " + String.format("%,d", amount) + "원 충전을 신청했습니다. 본사 승인을 기다리는 중입니다.");
            notices.statusToRequester(r, ownerId);
        }
    }

    /**
     * 점주가 직원의 예치금 충전 요청을 카드 충전과 연결하기 전에 부른다 (상태는 바꾸지 않는다).
     * 카드 충전이 끝나면 {@link #closeDepositCharge}로 요청을 닫는다.
     */
    @Transactional(readOnly = true)
    public void requireLinkableDepositCharge(Long ownerId, Long requestId) {
        ChangeRequest r = requestRepository.findById(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        checkLinkableDepositCharge(loadUser(ownerId), r);
    }

    /**
     * 예치금 충전 요청을 잠그고 연결할 수 있는지 확인한다. 같은 요청에 충전이 두 번 연결되지 않게,
     * 연결하는 쪽(충전 신청·카드 승인 시작)이 이 잠금 안에서 다른 연결이 없는지 확인한다 ({@code DepositChargeLinkGuard}).
     */
    @Transactional
    public void lockLinkableDepositCharge(Long ownerId, Long requestId) {
        ChangeRequest r = requestRepository.findByIdWithLock(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        checkLinkableDepositCharge(loadUser(ownerId), r);
    }

    /** 같은 매장의, 아직 끝나지 않은 예치금 충전 요청이어야 점주의 충전과 연결할 수 있다 */
    private static void checkLinkableDepositCharge(User owner, ChangeRequest r) {
        if (!sameStore(owner, r)) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        }
        if (r.getCategory() != ChangeRequestCategory.DEPOSIT_CHARGE || r.getStatus().isFinished()) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS, "처리 중인 예치금 충전 요청에만 연결할 수 있습니다.");
        }
    }

    @Transactional(readOnly = true)
    public Optional<Long> findRequesterId(Long requestId) {
        return requestRepository.findRequesterId(requestId);
    }

    /**
     * 본사가 점주의 충전 신청을 승인·반려했을 때, 연결된 직원의 예치금 충전 요청도 함께 끝낸다.
     * 이미 끝난 요청이거나 예치금 충전 요청이 아니면 건드리지 않는다 (충전 처리 자체는 막지 않는다).
     */
    @Transactional
    public void closeDepositCharge(Long requestId, Long adminId, boolean approved, String message) {
        ChangeRequest r = requestRepository.findByIdWithLock(requestId).orElse(null);
        if (r == null || r.getCategory() != ChangeRequestCategory.DEPOSIT_CHARGE || r.getStatus().isFinished()) {
            log.info("[수정 요청] 연결된 예치금 충전 요청을 닫지 않음: id={}", requestId);
            return;
        }
        r.changeStatus(loadUser(adminId), approved ? ChangeRequestStatus.DONE : ChangeRequestStatus.REJECTED, message);
        notices.statusToRequester(r, adminId);
    }

    // ──────────────────────────────────────────────────────────────────

    /** 요청한 본인, 같은 매장 점주·직원, (본사 처리 요청이면) 본사가 볼 수 있다. 다른 직원의 개인적인 요청은 직원끼리 보지 못한다 */
    private static boolean canView(User user, ActorRole role, ChangeRequest r) {
        if (role == ActorRole.ADMIN) return r.getHandler() == Handler.HQ;
        return isRequesterOrOwner(user, role, r) || (sameStore(user, r) && !r.getCategory().isPersonal());
    }

    /** 요청한 본인이나 같은 매장 점주. 매장에서 이 요청에 이어서 할 일(돌려보냈다고 알리기)을 할 수 있다 */
    private static boolean isRequesterOrOwner(User user, ActorRole role, ChangeRequest r) {
        return r.getRequester().getId().equals(user.getId()) || (role == ActorRole.OWNER && sameStore(user, r));
    }

    /** 점주 처리 요청은 같은 매장 점주만, 본사 처리 요청은 본사만 상태를 바꿀 수 있다. */
    private static boolean canHandle(User user, ActorRole role, ChangeRequest r) {
        if (r.getHandler() == Handler.OWNER) {
            return role == ActorRole.OWNER && sameStore(user, r);
        }
        return role == ActorRole.ADMIN;
    }

    private static boolean sameStore(User user, ChangeRequest r) {
        return user.getStore() != null && user.getStore().getId().equals(r.getStore().getId());
    }

    private static void assertStore(Long expected, Long actual) {
        if (actual == null || !actual.equals(expected)) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        }
    }

    private User loadUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
    }

    /** 예치금 충전 요청 금액: 1원 이상 1억 원 이하 */
    private static void validateDepositAmount(Long amount) {
        if (amount == null || amount <= 0) {
            throw new InoutException(ErrorCode.INVALID_AMOUNT, "충전을 요청할 금액을 입력해 주세요.");
        }
        if (amount > MAX_DEPOSIT_REQUEST) {
            throw new InoutException(ErrorCode.INVALID_AMOUNT, "한 번에 1억 원까지 요청할 수 있습니다.");
        }
    }
}
