package com.jstudy.inout.request.service;

import com.jstudy.inout.payment.entity.DepositSource;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.service.ShortageResendService;
import com.jstudy.inout.payment.dto.DepositDto;
import com.jstudy.inout.payment.service.DepositService;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ConfirmLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ReturnLine;
import com.jstudy.inout.request.dto.ChangeRequestDtos.WrongItemQuantity;
import com.jstudy.inout.request.entity.ChangeRequest;
import com.jstudy.inout.request.entity.ChangeRequestItem;
import com.jstudy.inout.request.entity.ChangeRequestWrongItem;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.request.entity.IssueStoreStock;
import com.jstudy.inout.request.repository.ChangeRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StockReceivingHistory;
import com.jstudy.inout.stock.entity.StockUsageHistory;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.entity.StoreStockChangeType;
import com.jstudy.inout.stock.entity.StoreStockHistory;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockReceivingHistoryRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 발주의 수량 부족·파손·오배송 신고를 본사가 처리한다. 재고는 물건이 실제로 있는 곳에 맞춰 바뀐다.
 *
 * <ol>
 *   <li>확인({@link #confirm}): 실제로 덜 왔거나 파손된 수량을 정한다.
 *       매장이 받은 것으로 적었으면 매장 재고에서 빼고, 본사 창고에 남아 있었으면 본사 재고로 되돌린다. 파손품은 되돌리지 않는다.
 *       오배송이면 잘못 나간 상품을 본사 재고에서 뺀다 (이미 창고에 없는데 발주 승인 때는 다른 상품이 빠졌으므로).</li>
 *   <li>다시 보내기({@link #resend}): 기존 부족분 보충 발송을 쓴다. 보낼 때 본사 재고가 줄고, 매장이 받을 때 매장 재고가 는다.</li>
 *   <li>환불({@link #refund}): 발주 때 단가 × 수량을 매장 예치금에 넣는다.</li>
 *   <li>돌려받기({@link #receiveReturn}): 잘못 간 상품을 받아 다시 팔 수 있는 만큼 본사 재고에 넣는다.</li>
 *   <li>확인한 품목이 모두 채워지거나 환불되고 잘못 간 상품도 정리되면 신고는 저절로 완료된다.</li>
 * </ol>
 *
 * 잠그는 순서는 배송 → 요청 → 본사 재고 → 매장 재고 → 예치금. 잠금을 기다리는 동안 다른 처리가 바꾼 수량을 읽어야 해서
 * READ_COMMITTED로 둔다 (MySQL 기본값은 기다리기 전의 값을 보여 준다).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeliveryIssueService {

    private final ChangeRequestRepository requestRepository;
    private final DeliveryRepository deliveryRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final ItemRepository itemRepository;
    private final StockReceivingHistoryRepository receivingHistoryRepository;
    private final StockUsageHistoryRepository usageHistoryRepository;
    private final StoreStockRepository storeStockRepository;
    private final StoreStockHistoryRepository storeStockHistoryRepository;
    private final UserRepository userRepository;
    private final ShortageResendService shortageResendService;
    private final DepositService depositService;
    private final ChangeRequestNotices notices;
    private final EntityManager entityManager;

    /** 신고한 수량을 확인해 재고에 반영한다. 한 신고에 한 번만 할 수 있다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public void confirm(Long adminId, ActorRole role, Long requestId, List<ConfirmLine> input, List<WrongItemQuantity> wrongInput) {
        Locked t = lock(adminId, role, requestId);
        ChangeRequest r = t.request();
        if (r.isConfirmed()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 수량을 확인한 신고입니다.");
        }
        boolean damaged = r.getIssueType() == DeliveryIssueType.DAMAGED;

        // 1) 모두 검사한다 (하나라도 틀리면 아무것도 바꾸지 않는다)
        Map<Long, ConfirmLine> lines = new LinkedHashMap<>();
        for (ConfirmLine line : input) {
            checkConfirm(t.detail(line.orderDetailId()), line);
            if (lines.put(line.orderDetailId(), line) != null) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "같은 품목이 두 번 들어 있습니다.");
            }
        }
        if (r.getItems().stream().anyMatch(i -> !lines.containsKey(i.getOrderDetail().getOrderDetailId()))) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "신고된 품목의 확인 수량을 모두 입력해 주세요.");
        }
        List<ConfirmLine> problems = lines.values().stream().filter(l -> l.quantity() > 0)
                .sorted(Comparator.comparing(l -> t.detail(l.orderDetailId()).getItem().getItemId())).toList();
        Map<Long, Integer> wrongItems = checkWrongItems(r, wrongInput);
        if (problems.isEmpty() && wrongItems.values().stream().allMatch(q -> q == 0)) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "확인한 수량이 모두 0개입니다. 문제가 없는 신고는 사유를 적어 반려해 주세요.");
        }

        // 2) 바꿀 재고를 상품 번호 순으로 잠그고, 재고가 모자라지 않는지 본다
        Map<Long, Item> hqStocks = lockItems(Stream.concat(
                problems.stream().filter(l -> !damaged && l.backToHq()).map(l -> t.detail(l.orderDetailId()).getItem().getItemId()),
                wrongItems.keySet().stream()));
        wrongItems.forEach((itemId, qty) -> {
            Item item = hqStocks.get(itemId);
            if (item.getCurrentStock() < qty) {
                throw new InoutException(ErrorCode.STOCK_SHORTAGE, "[" + item.getName() + "] 본사 재고 기록이 " + item.getCurrentStock()
                        + "개라 잘못 나간 " + qty + "개를 뺄 수 없습니다. 상품 상세에서 본사 재고를 먼저 맞춰 주세요.");
            }
        });
        Map<Long, StoreStock> storeStocks = new HashMap<>();
        for (ConfirmLine l : problems) {
            if (l.storeStock() == IssueStoreStock.IN_STOCK) {
                storeStocks.put(l.orderDetailId(), lockStoreStock(r, t.detail(l.orderDetailId()), l.quantity()));
            }
        }

        // 3) 반영
        String memo = String.format("[%s 신고#%d 발주#%d]", r.getIssueType().getLabel(), r.getId(), r.getRefId());
        for (ConfirmLine l : problems) {
            OrderDetail od = t.detail(l.orderDetailId());
            int qty = l.quantity();
            if (l.storeStock() != IssueStoreStock.NOT_COUNTED) {
                od.takeBackReceived(qty);
            }
            if (damaged) {
                od.addDamaged(qty);
            }
            StoreStock storeStock = storeStocks.get(l.orderDetailId());
            if (storeStock != null) {
                storeStock.decrease(qty);
                storeStockHistoryRepository.save(StoreStockHistory.builder().storeStock(storeStock).user(t.admin())
                        .type(StoreStockChangeType.ADJUST).changeQty(-qty).memo(memo + " 본사 확인").build());
            }
            if (!damaged && l.backToHq()) {
                Item item = hqStocks.get(od.getItem().getItemId());
                od.addReturnedToHq(qty);
                item.addStock(qty);
                receivingHistoryRepository.save(StockReceivingHistory.builder().item(item).user(t.admin())
                        .receivingQuantity(qty).resultStock(item.getCurrentStock()).memo(memo + " 창고에 남아 있던 수량").build());
            }
        }
        wrongItems.forEach((itemId, qty) -> {
            Item item = hqStocks.get(itemId);
            if (qty > 0) {
                item.removeStock(qty);
                usageHistoryRepository.save(StockUsageHistory.builder().item(item).user(t.admin())
                        .usageQuantity(qty).resultStock(item.getCurrentStock()).memo(memo + " 잘못 나간 수량").build());
            }
            r.confirmWrongItem(item, qty);
        });
        lines.values().forEach(l -> r.confirmItem(t.detail(l.orderDetailId()), l.quantity(), l.storeStock(), !damaged && l.backToHq()));
        r.startHandling(t.admin());
        String wrongText = wrongItems.entrySet().stream().filter(e -> e.getValue() > 0)
                .map(e -> hqStocks.get(e.getKey()).getName() + " " + e.getValue() + "개").collect(Collectors.joining(", "));
        r.addLog(t.admin(), "수량을 확인했습니다: " + Stream.concat(problems.stream()
                .map(l -> t.detail(l.orderDetailId()).getItem().getName() + " " + l.quantity() + "개 (" + l.storeStock().getLabel()
                        + (damaged ? "" : l.backToHq() ? ", 본사 재고로 되돌림" : ", 배송 중 분실") + ")"),
                wrongText.isEmpty() ? Stream.empty() : Stream.of("잘못 간 상품 " + wrongText + " (본사 재고에서 뺌)"))
                .collect(Collectors.joining(", ")));
        // [수령 확인]에서 보충까지 이미 끝난 신고면 바로 완료된다
        r.completeIfSettled(t.admin());
        if (r.isWaitingReturn()) {
            notices.toStore(r, "잘못 온 상품을 본사로 보내 주세요 (발주 #" + r.getRefId() + ")", wrongText, adminId);
        } else {
            notices.statusToRequester(r, adminId);
        }
        log.info("[배송 이상] 수량 확인: requestId={}, orderId={}, 품목 {}개, by={}", r.getId(), r.getRefId(), problems.size(), adminId);
    }

    /** 잘못 간 상품과 수량 (상품 번호 → 수량). 신고된 상품은 모두 있어야 하고, 신고에 없던 상품도 본사가 더할 수 있다 */
    private static Map<Long, Integer> checkWrongItems(ChangeRequest r, List<WrongItemQuantity> input) {
        if (r.getIssueType() != DeliveryIssueType.WRONG_ITEM && !input.isEmpty()) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "오배송 신고에서만 잘못 간 상품을 적을 수 있습니다.");
        }
        Map<Long, Integer> result = new LinkedHashMap<>();
        for (WrongItemQuantity line : input) {
            if (result.put(line.itemId(), line.quantity()) != null) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "같은 상품이 두 번 들어 있습니다.");
            }
        }
        if (r.getWrongItems().stream().anyMatch(w -> !result.containsKey(w.getItem().getItemId()))) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "잘못 왔다고 신고된 상품의 확인 수량을 모두 입력해 주세요.");
        }
        return result;
    }

    private static void checkConfirm(OrderDetail od, ConfirmLine line) {
        if (line.quantity() == 0) {
            return;
        }
        String name = od.getItem().getName();
        if (od.getReceivedQuantity() == null) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "[" + name + "] 받은 수량 기록이 없어 재고로 처리할 수 없습니다.");
        }
        if (line.storeStock() == null) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "[" + name + "] 매장 재고에 들어 있는지 골라 주세요.");
        }
        if (line.storeStock() == IssueStoreStock.NOT_COUNTED && line.quantity() > od.unaccounted()) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "[" + name + "] 매장이 빼고 적은 수량은 " + od.unaccounted()
                    + "개입니다. 받은 수량에 들어 있으면 매장 재고에서 빼도록 골라 주세요.");
        }
        if (line.storeStock() != IssueStoreStock.NOT_COUNTED && line.quantity() > od.getReceivedQuantity()) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "[" + name + "] 매장이 받았다고 적은 수량은 "
                    + od.getReceivedQuantity() + "개입니다. 확인한 수량을 다시 봐 주세요.");
        }
    }

    /** 확인한 품목의 부족분을 본사 재고에서 다시 보낸다. 매장이 받으면 저절로 완료된다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public void resend(Long adminId, ActorRole role, Long requestId, List<ItemQuantity> input) {
        Locked t = lock(adminId, role, requestId);
        Map<OrderDetail, Integer> lines = settleLines(t, input);
        shortageResendService.resend(t.request().getRefId(), adminId, lines.entrySet().stream()
                .collect(Collectors.toMap(e -> e.getKey().getOrderDetailId(), Map.Entry::getValue)));
        t.request().addLog(t.admin(), "다시 보냈습니다: " + describe(lines));
    }

    /** 확인한 품목의 부족분을 발주 때 단가로 매장 예치금에 환불한다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void refund(Long adminId, ActorRole role, Long requestId, List<ItemQuantity> input) {
        Locked t = lock(adminId, role, requestId);
        ChangeRequest r = t.request();
        Map<OrderDetail, Integer> lines = settleLines(t, input);
        long amount = lines.entrySet().stream().mapToLong(e -> e.getKey().getItemPriceSnapshot() * e.getValue()).sum();
        User payee = payee(r, t.delivery().getOrderRequest());

        lines.forEach(OrderDetail::addRefunded);
        depositService.refundDeposit(payee.getId(), adminId, DepositDto.RefundRequest.builder()
                .amount(amount)
                .description(r.getIssueType().getLabel() + " 환불 (발주 #" + r.getRefId() + ", 신고 #" + r.getId() + ")")
                .build(), DepositSource.deliveryIssue(r.getRefId(), r.getId()));
        String won = String.format("%,d원", amount);
        r.addLog(t.admin(), "예치금 " + won + "을 환불했습니다: " + describe(lines));
        boolean done = r.completeIfSettled(t.admin());
        notices.toStore(r, "발주 #" + r.getRefId() + " " + r.getIssueType().getLabel() + " 환불 " + won + "이 예치금에 들어왔습니다",
                describe(lines) + (done ? " · 신고 처리가 끝났습니다" : ""), adminId);
        // 같은 품목을 가리키는 다른 신고도 이 환불로 끝났을 수 있다
        completeSettled(r.getRefId(), t.admin());
        log.info("[배송 이상] 환불: requestId={}, orderId={}, amount={}, by={}", r.getId(), r.getRefId(), amount, adminId);
    }

    /** 잘못 간 상품을 정리한다. 다시 팔 수 있는 수량은 본사 재고에 넣고, 나머지는 못 쓰거나 돌려받지 않은 것으로 끝낸다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public void receiveReturn(Long adminId, ActorRole role, Long requestId, List<ReturnLine> input) {
        Locked t = lock(adminId, role, requestId);
        ChangeRequest r = t.request();
        Map<ChangeRequestWrongItem, Integer> lines = new LinkedHashMap<>();
        for (ReturnLine line : input) {
            ChangeRequestWrongItem wrong = r.getWrongItems().stream()
                    .filter(w -> w.getItem().getItemId().equals(line.itemId()) && w.isWaitingReturn()).findFirst()
                    .orElseThrow(() -> new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "돌려받을 상품이 아니거나 이미 정리한 상품입니다."));
            if (line.restockQuantity() > wrong.getConfirmedQuantity()) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "[" + wrong.getItem().getName() + "] 잘못 간 수량은 "
                        + wrong.getConfirmedQuantity() + "개입니다.");
            }
            if (lines.put(wrong, line.restockQuantity()) != null) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "같은 상품이 두 번 들어 있습니다.");
            }
        }
        Map<Long, Item> hqStocks = lockItems(lines.entrySet().stream().filter(e -> e.getValue() > 0).map(e -> e.getKey().getItem().getItemId()));

        String memo = String.format("[%s 신고#%d 발주#%d] 돌려받은 수량", r.getIssueType().getLabel(), r.getId(), r.getRefId());
        lines.forEach((wrong, qty) -> {
            wrong.finishReturn(qty);
            if (qty > 0) {
                Item item = hqStocks.get(wrong.getItem().getItemId());
                item.addStock(qty);
                receivingHistoryRepository.save(StockReceivingHistory.builder().item(item).user(t.admin())
                        .receivingQuantity(qty).resultStock(item.getCurrentStock()).memo(memo).build());
            }
        });
        r.addLog(t.admin(), "잘못 간 상품을 정리했습니다: " + lines.entrySet().stream()
                .map(e -> e.getKey().getItem().getName() + " " + e.getKey().getConfirmedQuantity() + "개 중 " + e.getValue() + "개를 본사 재고에 넣음")
                .collect(Collectors.joining(", ")));
        if (r.completeIfSettled(t.admin())) {
            notices.statusToRequester(r, adminId);
        }
        log.info("[배송 이상] 잘못 간 상품 정리: requestId={}, 상품 {}개, by={}", r.getId(), lines.size(), adminId);
    }

    /** 부족이 채워지거나 환불된 뒤 부른다: 그 발주의 신고 가운데 처리할 것이 남지 않은 것을 완료한다 (배송을 잠근 채로 부른다) */
    @Transactional
    public void completeSettled(Long orderId, User actor) {
        for (Long id : requestRepository.findOpenStockIssueIds(orderId)) {
            requestRepository.findByIdWithLock(id).filter(r -> r.completeIfSettled(actor))
                    .ifPresent(r -> notices.statusToRequester(r, actor.getId()));
        }
    }

    // ──────────────────────────────────────────────────────────────────

    /** 잠그고 확인을 마친 신고와 그 발주에서 보낸 품목 */
    private record Locked(ChangeRequest request, Delivery delivery, User admin, Map<Long, OrderDetail> details) {
        OrderDetail detail(Long id) {
            OrderDetail od = details.get(id);
            if (od == null) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "이 발주에서 보낸 품목이 아닙니다.");
            }
            return od;
        }
    }

    private Locked lock(Long adminId, ActorRole role, Long requestId) {
        if (role != ActorRole.ADMIN) {
            throw new InoutException(ErrorCode.FORBIDDEN);
        }
        ChangeRequest r = requestRepository.findById(requestId)
                .orElseThrow(() -> new InoutException(ErrorCode.CHANGE_REQUEST_NOT_FOUND));
        if (!r.isStockIssue()) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS, "발주의 수량 부족·파손·오배송 신고만 재고로 처리할 수 있습니다.");
        }
        Delivery delivery = deliveryRepository.findByOrderIdForUpdate(r.getRefId())
                .orElseThrow(() -> new InoutException(ErrorCode.DELIVERY_NOT_FOUND));
        // 잠금을 기다리는 동안 다른 사람이 처리했을 수 있어 최신 값으로 다시 읽는다
        entityManager.refresh(r, LockModeType.PESSIMISTIC_WRITE);
        if (r.getStatus().isFinished()) {
            throw new InoutException(ErrorCode.ALREADY_PROCESSED, "이미 처리가 끝난 요청입니다.");
        }
        if (!delivery.isReceived()) {
            throw new InoutException(ErrorCode.INVALID_DELIVERY_STATUS, "매장이 수령 확인한 뒤에 처리할 수 있습니다.");
        }
        User admin = userRepository.findById(adminId).orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));
        Map<Long, OrderDetail> details = orderDetailRepository.findAllWithItemByOrderId(r.getRefId()).stream()
                .filter(od -> od.getStatus() == OrderDetailStatus.APPROVED)
                .collect(Collectors.toMap(OrderDetail::getOrderDetailId, Function.identity()));
        return new Locked(r, delivery, admin, details);
    }

    /** 다시 보내거나 환불할 수량: 확인한 품목만, 0 ~ 남은 부족. 0개인 줄은 뺀다 */
    private static Map<OrderDetail, Integer> settleLines(Locked t, List<ItemQuantity> input) {
        if (!t.request().isConfirmed()) {
            throw new InoutException(ErrorCode.INVALID_REQUEST_STATUS, "먼저 신고한 수량을 확인해 주세요.");
        }
        Map<OrderDetail, Integer> result = new LinkedHashMap<>();
        for (ItemQuantity line : input) {
            OrderDetail od = t.detail(line.orderDetailId());
            boolean confirmed = t.request().getItems().stream().filter(ChangeRequestItem::isConfirmedProblem)
                    .anyMatch(i -> i.getOrderDetail().getOrderDetailId().equals(line.orderDetailId()));
            int max = confirmed ? od.remainingShortage() : 0;
            if (line.quantity() > max) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "[" + od.getItem().getName() + "] " + max + "개까지 처리할 수 있습니다.");
            }
            if (line.quantity() > 0 && result.put(od, line.quantity()) != null) {
                throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "같은 품목이 두 번 들어 있습니다.");
            }
        }
        if (result.isEmpty()) {
            throw new InoutException(ErrorCode.INVALID_ISSUE_QUANTITY, "처리할 수량을 1개 이상 입력해 주세요.");
        }
        return result;
    }

    /**
     * 본사 재고를 상품 번호 순으로 잠그고 최신 값으로 읽는다 (상품 번호 → 상품).
     * 품목과 함께 이미 읽어 둔 상품이라 잠금 조회(findByIdWithLock)를 쓰면, 기다리는 사이 바뀐 버전과 부딪혀 실패한다.
     * 그래서 잠그면서 바로 다시 읽는다.
     */
    private Map<Long, Item> lockItems(Stream<Long> itemIds) {
        Map<Long, Item> locked = new LinkedHashMap<>();
        itemIds.distinct().sorted().forEach(id -> {
            Item item = itemRepository.findById(id).orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));
            entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);
            locked.put(id, item);
        });
        return locked;
    }

    private StoreStock lockStoreStock(ChangeRequest r, OrderDetail od, int qty) {
        StoreStock stock = storeStockRepository.findByStoreAndItemWithLock(r.getStore().getId(), od.getItem().getItemId()).orElse(null);
        int now = stock == null ? 0 : stock.getQuantity();
        if (now < qty) {
            throw new InoutException(ErrorCode.STORE_STOCK_SHORTAGE, "[" + od.getItem().getName() + "] 매장 재고가 " + now
                    + "개라 " + qty + "개를 뺄 수 없습니다. 점주가 이미 재고에서 뺐으면 그렇게 골라 주세요.");
        }
        return stock;
    }

    /** 환불받을 매장 사람: 예치금은 매장에 있으므로, 지금도 신고한 매장에 속한 사람이어야 한다 (옮긴 매장으로 환불되지 않게) */
    private static User payee(ChangeRequest r, OrderRequest order) {
        return Stream.of(order.getProcessUser(), order.getRequestUser(), r.getRequester())
                .filter(Objects::nonNull)
                .filter(u -> u.getStore() != null && u.getStore().getId().equals(r.getStore().getId()))
                .findFirst()
                .orElseThrow(() -> new InoutException(ErrorCode.STORE_REQUIRED, "환불받을 매장의 점주나 직원을 찾을 수 없습니다."));
    }

    private static String describe(Map<OrderDetail, Integer> lines) {
        return lines.entrySet().stream().map(e -> e.getKey().getItem().getName() + " " + e.getValue() + "개")
                .collect(Collectors.joining(", "));
    }
}
