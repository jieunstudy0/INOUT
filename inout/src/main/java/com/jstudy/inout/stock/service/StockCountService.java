package com.jstudy.inout.stock.service;

import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.NotificationEvent.Target;
import com.jstudy.inout.notification.service.Notifier;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.stock.dto.count.StockCountApplyResponse;
import com.jstudy.inout.stock.dto.count.StockCountSheetResponse;
import com.jstudy.inout.stock.dto.count.StockCountSubmitRequest;
import com.jstudy.inout.stock.dto.count.StockCountSummaryResponse;
import com.jstudy.inout.stock.entity.StockCountLine;
import com.jstudy.inout.stock.entity.StockCountReason;
import com.jstudy.inout.stock.entity.StockCountSheet;
import com.jstudy.inout.stock.entity.StockCountSheet.AiReading;
import com.jstudy.inout.stock.entity.StockCountStatus;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.entity.StoreStockChangeType;
import com.jstudy.inout.stock.entity.StoreStockHistory;
import com.jstudy.inout.stock.repository.StockCountSheetRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 매장 재고 실사표: 만들기 → (AI 읽기) → 직원 제출 → 점주 승인(매장 재고 반영) / 반려.
 *
 * 반영 수량은 "실재고 - 출력 시점 매장 재고"(차이)이고, 이 차이를 지금 매장 재고에 더한다.
 * 출력 후 승인까지 사이에 들어온 수령·사용 기록을 덮어쓰지 않기 위해서다.
 * (실재고로 그대로 덮어쓰면, 그사이 사용한 수량이 다시 살아난다.)
 *
 * 모든 조회·처리는 로그인한 사용자의 소속 매장 실사표로 제한한다 (CROSS_STORE_FORBIDDEN).
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class StockCountService {

    /** "최근 사용 상품"으로 볼 기간 */
    static final long RECENT_USE_HOURS = 24;
    private static final int LIST_LIMIT = 30;
    private static final DateTimeFormatter CODE_FORMAT = DateTimeFormatter.ofPattern("yyMMdd-HHmm");

    private final StockCountSheetRepository sheetRepository;
    private final StoreStockRepository storeStockRepository;
    private final StoreStockHistoryRepository historyRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final Notifier notifier;
    private final LowStockNotifier lowStockNotifier;

    // ──────────────────────────────────────────────────────────────────
    // 만들기
    // ──────────────────────────────────────────────────────────────────

    /** 직원·점주가 [지금 만들기]를 누른 경우: 소속 매장 실사표를 만든다. */
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Long createSheet(Long userId, boolean full) {
        User creator = loadUser(userId);
        return createSheetForStore(creator.getStore() == null ? null : creator.getStore().getId(), creator, full);
    }

    /**
     * 매장 실사표를 만든다. 대상은 매장 재고가 안전재고 이하인 상품과, 최근 24시간 안에 사용 처리한 상품이다.
     * 전체 실사(full)면 나머지 상품도 모두 올린다. 기록 없이 없어진 상품은 전체를 세어야 찾을 수 있다.
     * 줄은 매장 보관 위치 순서로 정렬해 직원이 매장을 한 방향으로 돌며 셀 수 있게 한다.
     *
     * @param creator 만든 사람. 스케줄러가 만들면 null.
     * @param full    매장의 모든 상품을 셀지 (한 달에 한 번쯤 쓰는 전체 실사)
     *
     * REPEATABLE_READ: 매장 재고 수량과 마지막 실사 이력 번호를 같은 순간의 값으로 읽어야 한다.
     * 두 조회 사이에 다른 승인이 끝나면, 수량은 승인 전인데 이력 번호는 승인 후가 되어 그 승인분을 한 번 더 빼게 된다.
     */
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Long createSheetForStore(Long storeId, User creator, boolean full) {
        if (storeId == null) {
            throw new InoutException(ErrorCode.STORE_REQUIRED);
        }
        Store store = storeRepository.findById(storeId)
                .orElseThrow(() -> new InoutException(ErrorCode.STORE_NOT_FOUND));

        Map<Long, StockCountReason> reasonById = new LinkedHashMap<>();
        Map<Long, StoreStock> stockById = new HashMap<>();
        for (StoreStock s : storeStockRepository.findLowStockByStore(storeId)) {
            reasonById.put(s.getId(), StockCountReason.LOW_STOCK);
            stockById.put(s.getId(), s);
        }
        List<Long> recentlyUsed = historyRepository.findStoreStockIdsChangedSince(
                        storeId, StoreStockChangeType.USE, LocalDateTime.now().minusHours(RECENT_USE_HOURS)).stream()
                .filter(id -> !reasonById.containsKey(id))
                .toList();
        for (StoreStock s : storeStockRepository.findAllById(recentlyUsed)) {
            if (Boolean.TRUE.equals(s.getItem().getDeleted())) {
                continue;
            }
            reasonById.put(s.getId(), StockCountReason.RECENT_USE);
            stockById.put(s.getId(), s);
        }
        if (full) {
            for (StoreStock s : storeStockRepository.findAllByStoreWithItem(storeId)) {
                reasonById.putIfAbsent(s.getId(), StockCountReason.FULL_COUNT);
                stockById.putIfAbsent(s.getId(), s);
            }
        }

        if (reasonById.isEmpty()) {
            if (full) {
                throw new InoutException(ErrorCode.STOCK_COUNT_NO_TARGET, "매장에 등록된 상품이 없습니다.");
            }
            throw new InoutException(ErrorCode.STOCK_COUNT_NO_TARGET);
        }

        List<StoreStock> ordered = stockById.values().stream()
                .sorted(Comparator
                        .comparing((StoreStock s) -> s.getLocation() == null ? null : s.getLocation().toUpperCase(),
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(s -> s.getItem().getName()))
                .toList();

        Map<Long, Long> lastCountIds = new HashMap<>();
        for (Object[] row : historyRepository.findLastIds(storeId, StoreStockChangeType.COUNT)) {
            lastCountIds.put((Long) row[0], (Long) row[1]);
        }
        List<StockCountLine> lines = new ArrayList<>();
        int lineNo = 1;
        for (StoreStock s : ordered) {
            lines.add(StockCountLine.builder()
                    .lineNo(lineNo++)
                    .storeStock(s)
                    .reason(reasonById.get(s.getId()))
                    .lastCountHistoryId(lastCountIds.getOrDefault(s.getId(), 0L))
                    .build());
        }

        StockCountSheet sheet = sheetRepository.save(
                StockCountSheet.create(nextSheetCode(storeId), store, creator, full, lines));
        log.info("[재고 실사] 실사표 생성: id={}, storeId={}, code={}, 전체={}, 품목 {}개",
                sheet.getId(), storeId, sheet.getSheetCode(), full, lines.size());
        if (creator == null) {
            // 아침 자동 생성일 때만 알린다 (직접 만든 사람은 이미 화면을 보고 있다).
            notifier.send(NotificationType.STOCK_COUNT_READY, "오늘 재고 실사표가 준비되었습니다",
                    lines.size() + "품목 · 영수증을 출력해 실재고를 적어 주세요.", null,
                    Target.storeEmployees(storeId, "/emp/stock-counts"));
        }
        return sheet.getId();
    }

    /** 실사표가 있는 매장 목록 (스케줄러용) */
    public List<Long> storeIdsWithStock() {
        return storeStockRepository.findStoreIdsWithStock();
    }

    /** SC{매장ID}-251123-0900 형식. 같은 분에 여러 장을 만들면 -2, -3을 붙인다. */
    private String nextSheetCode(Long storeId) {
        String base = "SC" + storeId + "-" + LocalDateTime.now().format(CODE_FORMAT);
        String code = base;
        for (int seq = 2; sheetRepository.existsBySheetCode(code); seq++) {
            code = base + "-" + seq;
        }
        return code;
    }

    // ──────────────────────────────────────────────────────────────────
    // 조회
    // ──────────────────────────────────────────────────────────────────

    public List<StockCountSummaryResponse> getRecentSheets(Long userId, StockCountStatus status) {
        Long storeId = StoreStockService.storeIdOf(loadUser(userId));
        PageRequest page = PageRequest.of(0, LIST_LIMIT);
        List<StockCountSheet> sheets = status == null
                ? sheetRepository.findAllByStore_IdOrderByIdDesc(storeId, page)
                : sheetRepository.findAllByStore_IdAndStatusOrderByIdDesc(storeId, status, page);
        return sheets.stream().map(StockCountSummaryResponse::from).toList();
    }

    /** 직원 화면·영수증 출력용. 지금 재고는 싣지 않는다(영수증에는 출력 시점 수량만 찍는다). */
    public StockCountSheetResponse getSheet(Long userId, Long sheetId) {
        return StockCountSheetResponse.from(findOwnStoreSheet(userId, sheetId));
    }

    /** 점주 확인 화면용. 매장 재고 행별 지금 수량과 승인 후 예상 수량을 함께 싣는다. */
    public StockCountSheetResponse getSheetForReview(Long ownerId, Long sheetId) {
        StockCountSheet sheet = findOwnStoreSheet(ownerId, sheetId);
        Map<Long, Integer> currentQty = new HashMap<>();
        // 전체 실사는 줄이 많다. 줄마다 따로 조회하지 않게 한 번에 불러온다.
        List<Long> stockIds = sheet.getLines().stream().map(l -> l.getStoreStock().getId()).toList();
        for (StoreStock stock : storeStockRepository.findAllById(stockIds)) {
            currentQty.put(stock.getId(), stock.getQuantity());
        }
        return StockCountSheetResponse.from(sheet, currentQty,
                sheet.getStatus() == StockCountStatus.APPLIED ? Map.of() : otherCountsSince(sheet), newerCounts(sheet));
    }

    /** 이 실사표보다 나중에 낸 실사로 이미 반영된 매장 재고 (매장 재고 ID → 그 실사의 제출 시각) */
    private Map<Long, LocalDateTime> newerCounts(StockCountSheet sheet) {
        Map<Long, LocalDateTime> result = new HashMap<>();
        if (sheet.getSubmittedAt() != null) {
            for (Object[] row : sheetRepository.findAppliedCountsAfter(
                    sheet.getStore().getId(), sheet.getId(), sheet.getSubmittedAt())) {
                result.put((Long) row[0], (LocalDateTime) row[1]);
            }
        }
        return result;
    }

    /** 이 실사표를 만든 뒤 다른 실사로 이미 고친 수량 (매장 재고 ID → 합계) */
    private Map<Long, Integer> otherCountsSince(StockCountSheet sheet) {
        Map<Long, Integer> result = new HashMap<>();
        for (Object[] row : historyRepository.sumCountedAfterSheetCreated(sheet.getId())) {
            result.put((Long) row[0], ((Number) row[1]).intValue());
        }
        return result;
    }

    /** AI에 넘길 줄 목록. 작성 중(OPEN)인 소속 매장 실사표만 사진을 받을 수 있다. */
    public StockCountSheetResponse getSheetForScan(Long userId, Long sheetId) {
        StockCountSheet sheet = findOwnStoreSheet(userId, sheetId);
        sheet.requireStatus(StockCountStatus.OPEN);
        return StockCountSheetResponse.from(sheet);
    }

    /** [영수증 첨부] 전 확인: 소속 매장 실사표이고, 제출 이후이며, 아직 영수증 사진이 없어야 한다. */
    public StockCountSheetResponse getSheetForAttach(Long userId, Long sheetId) {
        StockCountSheet sheet = findOwnStoreSheet(userId, sheetId);
        sheet.requireReceiptAttachable();
        return StockCountSheetResponse.from(sheet);
    }

    private StockCountSheet findOwnStoreSheet(Long userId, Long sheetId) {
        StockCountSheet sheet = sheetRepository.findById(sheetId)
                .orElseThrow(() -> new InoutException(ErrorCode.STOCK_COUNT_SHEET_NOT_FOUND));
        assertSameStore(loadUser(userId), sheet);
        return sheet;
    }

    // ──────────────────────────────────────────────────────────────────
    // AI 읽기 결과 기록 · 직원 제출
    // ──────────────────────────────────────────────────────────────────

    /** AI가 읽은 값을 참고용으로 저장한다. 재고는 바꾸지 않는다. (매장 확인은 getSheetForScan에서 끝냈다) */
    @Transactional
    public void recordAiReading(Long sheetId, Map<Integer, AiReading> readings, Boolean sheetCodeMatched, String photoUrl) {
        StockCountSheet sheet = sheetRepository.findByIdWithLock(sheetId)
                .orElseThrow(() -> new InoutException(ErrorCode.STOCK_COUNT_SHEET_NOT_FOUND));
        sheet.recordAiReading(readings, sheetCodeMatched, photoUrl);
    }

    /** 제출 후 첨부한 영수증을 AI가 읽은 값과 함께 저장한다. 실재고·매장 재고는 바꾸지 않는다. */
    @Transactional
    public void recordAttachedReceipt(Long sheetId, Map<Integer, AiReading> readings, Boolean sheetCodeMatched, String photoUrl) {
        StockCountSheet sheet = sheetRepository.findByIdWithLock(sheetId)
                .orElseThrow(() -> new InoutException(ErrorCode.STOCK_COUNT_SHEET_NOT_FOUND));
        sheet.attachReceipt(readings, sheetCodeMatched, photoUrl);
        log.info("[재고 실사] 영수증 첨부: id={}, 상태={}", sheetId, sheet.getStatus());
    }

    @Transactional
    public void submit(Long sheetId, Long employeeId, StockCountSubmitRequest request) {
        StockCountSheet sheet = sheetRepository.findByIdWithLock(sheetId)
                .orElseThrow(() -> new InoutException(ErrorCode.STOCK_COUNT_SHEET_NOT_FOUND));
        User employee = loadUser(employeeId);
        assertSameStore(employee, sheet);

        Map<Long, Integer> counts = new HashMap<>();
        for (StockCountSubmitRequest.Line line : request.getLines()) {
            counts.put(line.getLineId(), line.getCountedQty());
        }
        sheet.submit(employee, counts);
        notifier.send(NotificationType.STOCK_COUNT_SUBMITTED, "재고 실사가 제출되었습니다 (" + sheet.getSheetCode() + ")",
                employee.getName() + " 님 제출 · 확인 후 승인해 주세요.", employeeId,
                Target.storeOwners(sheet.getStore().getId(), "/owner/stock-counts"));
        log.info("[재고 실사] 제출: id={}, userId={}", sheetId, employeeId);
    }

    // ──────────────────────────────────────────────────────────────────
    // 점주 승인 · 반려
    // ──────────────────────────────────────────────────────────────────

    /**
     * 제출된 실재고를 매장 재고에 반영한다.
     * 1) 센 상품의 매장 재고를 itemId 오름차순으로 모두 락을 잡고(수령 확인과 같은 순서), 반영 후 0 이상인지 전부 검사한다.
     * 2) 전부 통과했을 때만 재고를 바꾸고 이력을 남긴다. 하나라도 실패하면 아무것도 바뀌지 않는다.
     *
     * 같은 상품이 두 실사표(매일 실사 · 전체 실사)에 올라 있으면 같은 차이를 둘 다 찾아낸다. 두 번 빼지 않도록,
     * 이 실사표를 만든 뒤 다른 실사로 이미 고친 수량은 빼고 반영한다.
     * 더 나중에 낸 실사로 이미 반영된 상품은 건너뛴다. 승인이 늦었다고 예전 숫자로 되돌아가면 안 되기 때문이다.
     * 이 승인으로 더 반영할 상품이 없어진 예전 실사표는 함께 정리한다.
     *
     * READ_COMMITTED: 락을 기다리는 동안 끝난 다른 승인의 이력을 읽어야 한다. MySQL 기본값(REPEATABLE READ)이면 기다리기 전 상태가 보인다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockCountApplyResponse approve(Long sheetId, Long ownerId) {
        // 같은 실사표를 두 번 승인해도 한 번만 반영되도록 실사표 행부터 잠근다.
        StockCountSheet sheet = sheetRepository.findByIdWithLock(sheetId)
                .orElseThrow(() -> new InoutException(ErrorCode.STOCK_COUNT_SHEET_NOT_FOUND));
        User owner = loadUser(ownerId);
        assertSameStore(owner, sheet);
        sheet.requireStatus(StockCountStatus.SUBMITTED);
        Long storeId = sheet.getStore().getId();
        List<StockCountSheet> olderWaiting = lockOlderWaiting(sheet);

        List<StockCountLine> counted = sheet.getLines().stream()
                .filter(l -> l.getDiff() != null)
                .sorted(Comparator.comparing(StockCountLine::getItemId))
                .toList();

        // 1) 검사: 락을 잡고 최신 수량을 다시 읽은 뒤, 반영 후 음수가 되는 상품이 있는지 본다.
        Map<Long, StoreStock> locked = new HashMap<>();
        for (StockCountLine line : counted) {
            StoreStock stock = storeStockRepository.findByStoreAndItemWithLock(storeId, line.getItemId())
                    .orElseThrow(() -> new InoutException(ErrorCode.STORE_STOCK_NOT_FOUND));
            // 실사표를 읽을 때 같은 행이 1차 캐시에 올라와 있어, 락을 잡은 뒤 최신 값으로 다시 읽는다.
            entityManager.refresh(stock, LockModeType.PESSIMISTIC_WRITE);
            locked.put(line.getItemId(), stock);
        }
        // 재고를 모두 잠근 뒤에 읽어야 바뀌지 않는다
        Map<Long, Integer> otherCounts = otherCountsSince(sheet);
        Map<Long, LocalDateTime> newer = newerCounts(sheet);
        List<StockCountLine> targets = counted.stream().filter(l -> !newer.containsKey(locked.get(l.getItemId()).getId())).toList();
        int skipped = counted.size() - targets.size();
        Map<Long, Integer> applyByItem = new HashMap<>();
        for (StockCountLine line : targets) {
            StoreStock stock = locked.get(line.getItemId());
            int apply = line.getDiff() - otherCounts.getOrDefault(stock.getId(), 0);
            if (stock.getQuantity() + apply < 0) {
                throw new InoutException(ErrorCode.STOCK_COUNT_NEGATIVE_RESULT, String.format(
                        "'%s'은(는) 지금 매장 재고가 %d개라 %d개를 빼면 0보다 작아집니다. 다시 세어 제출해 달라고 반려해 주세요.",
                        line.getItemName(), stock.getQuantity(), -apply));
            }
            applyByItem.put(line.getItemId(), apply);
        }

        // 2) 반영
        int increased = 0;
        int decreased = 0;
        int unchanged = 0;
        List<StoreStock> fell = new ArrayList<>();
        for (StockCountLine line : targets) {
            int apply = applyByItem.get(line.getItemId());
            line.markApplied(apply);
            if (apply == 0) {
                unchanged++;
                continue;
            }
            StoreStock stock = locked.get(line.getItemId());
            if (apply > 0) {
                stock.increase(apply);
                increased++;
            } else {
                if (stock.fallsLowBy(-apply)) {
                    fell.add(stock);
                }
                stock.decrease(-apply);
                decreased++;
            }
            int other = line.getDiff() - apply;
            historyRepository.save(StoreStockHistory.builder()
                    .storeStock(stock).user(owner).type(StoreStockChangeType.COUNT)
                    .changeQty(apply)
                    .memo(String.format("[실사 %s] 출력 시점 %d → 실재고 %d%s", sheet.getSheetCode(), line.getSystemQty(),
                            line.getCountedQty(), other == 0 ? "" : String.format(" (다른 실사로 이미 %+d)", other)))
                    .build());
        }

        sheet.markApplied(owner);
        if (sheet.getSubmittedBy() != null) {
            notifier.send(NotificationType.STOCK_COUNT_APPLIED, "재고 실사가 승인되어 반영되었습니다 (" + sheet.getSheetCode() + ")",
                    "늘어남 " + increased + " · 줄어듦 " + decreased + " · 일치 " + unchanged + "품목"
                            + (skipped == 0 ? "" : " · 더 최근 실사가 있어 건너뜀 " + skipped + "품목"), ownerId,
                    Target.user(sheet.getSubmittedBy().getId(), "/emp/stock-counts"));
        }
        lowStockNotifier.notifyFell(storeId, ownerId, fell);
        int superseded = closeSuperseded(olderWaiting, sheet, owner);
        log.info("[재고 실사] 승인: id={}, storeId={}, 증가 {} / 감소 {} / 일치 {} / 건너뜀 {}, 정리한 예전 실사표 {}",
                sheetId, storeId, increased, decreased, unchanged, skipped, superseded);
        return new StockCountApplyResponse(increased, decreased, unchanged, skipped, superseded);
    }

    /**
     * 이 실사표보다 먼저 냈고 아직 승인 대기인 실사표를 잠근다.
     * 두 승인이 서로를 기다리지 않도록 잠그는 순서는 늘 "실사표(나중에 낸 것부터 한 장씩) → 재고"이다.
     */
    private List<StockCountSheet> lockOlderWaiting(StockCountSheet sheet) {
        return sheetRepository.findWaitingIdsBefore(sheet.getStore().getId(), sheet.getId(), sheet.getSubmittedAt()).stream()
                .map(id -> sheetRepository.findByIdWithLock(id).orElseThrow(() -> new InoutException(ErrorCode.STOCK_COUNT_SHEET_NOT_FOUND)))
                // 기다리는 동안 승인·반려된 것은 뺀다
                .filter(s -> s.getStatus() == StockCountStatus.SUBMITTED)
                .toList();
    }

    /**
     * 먼저 냈고 아직 승인 대기인 실사표 가운데, 센 상품이 모두 더 나중 실사로 반영된 것을 닫는다.
     * 하나라도 반영할 상품이 남았으면 승인 대기로 둔다.
     */
    private int closeSuperseded(List<StockCountSheet> olderWaiting, StockCountSheet approved, User owner) {
        int closed = 0;
        for (StockCountSheet old : olderWaiting) {
            Map<Long, LocalDateTime> newer = newerCounts(old);
            boolean nothingLeft = old.getLines().stream()
                    .filter(l -> l.getDiff() != null)
                    .allMatch(l -> newer.containsKey(l.getStoreStock().getId()));
            if (!nothingLeft) {
                continue;
            }
            old.markSuperseded(owner);
            closed++;
            if (old.getSubmittedBy() != null) {
                notifier.send(NotificationType.STOCK_COUNT_APPLIED, "재고 실사가 최근 실사로 대체되었습니다 (" + old.getSheetCode() + ")",
                        "더 나중에 낸 실사(" + approved.getSheetCode() + ")가 승인되어 자동으로 정리되었습니다.", owner.getId(),
                        Target.user(old.getSubmittedBy().getId(), "/emp/stock-counts"));
            }
        }
        return closed;
    }

    /**
     * 점주가 직원이 첨부한 영수증(AI가 읽은 값)을 보고 한 줄의 실재고를 영수증 값으로 정정한다.
     * - 승인 대기: 제출값만 바꾼다. 승인할 때 바뀐 값으로 반영된다.
     * - 반영 완료: (영수증 값 - 제출값)만큼 지금 매장 재고를 더 고치고 이력(실사)을 남긴다. 0보다 작아지면 아무것도 바꾸지 않는다.
     * 어느 경우든 정정 전 값과 정정한 사람·시각을 줄에 남긴다. 한 줄은 한 번만 정정할 수 있다.
     * 더 나중에 낸 실사로 이미 반영된 상품은 정정하지 않는다. (READ_COMMITTED인 이유는 approve와 같다)
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StockCountSheetResponse correctLineToReceipt(Long sheetId, Long lineId, Long ownerId) {
        StockCountSheet sheet = sheetRepository.findByIdWithLock(sheetId)
                .orElseThrow(() -> new InoutException(ErrorCode.STOCK_COUNT_SHEET_NOT_FOUND));
        User owner = loadUser(ownerId);
        assertSameStore(owner, sheet);

        // 1) 검사 — 아무것도 바꾸기 전에 끝낸다
        StockCountLine line = sheet.lineForReceiptCorrection(lineId);
        int delta = line.receiptCorrectionDelta();
        int before = line.getCountedQty();
        StoreStock stock = null;
        if (sheet.getStatus() == StockCountStatus.APPLIED) {
            stock = storeStockRepository.findByStoreAndItemWithLock(sheet.getStore().getId(), line.getItemId())
                    .orElseThrow(() -> new InoutException(ErrorCode.STORE_STOCK_NOT_FOUND));
            // 실사표를 읽을 때 같은 행이 1차 캐시에 올라와 있을 수 있어, 락을 잡은 뒤 최신 값으로 다시 읽는다.
            entityManager.refresh(stock, LockModeType.PESSIMISTIC_WRITE);
            if (stock.getQuantity() + delta < 0) {
                throw new InoutException(ErrorCode.STOCK_COUNT_NEGATIVE_RESULT, String.format(
                        "'%s'은(는) 지금 매장 재고가 %d개라 %d개를 빼면 0보다 작아집니다.",
                        line.getItemName(), stock.getQuantity(), -delta));
            }
        }

        if (newerCounts(sheet).containsKey(line.getStoreStock().getId())) {
            throw new InoutException(ErrorCode.STOCK_COUNT_RECEIPT_NOT_APPLICABLE, "더 최근 실사로 이미 반영된 품목이라 정정할 수 없습니다.");
        }

        // 2) 반영
        line.correctToReceipt(owner, delta);
        if (stock != null) {
            boolean fell = delta < 0 && stock.fallsLowBy(-delta);
            if (delta > 0) {
                stock.increase(delta);
            } else {
                stock.decrease(-delta);
            }
            historyRepository.save(StoreStockHistory.builder()
                    .storeStock(stock).user(owner).type(StoreStockChangeType.COUNT)
                    .changeQty(delta)
                    .memo(String.format("[실사 %s 영수증 정정] 제출 %d → 영수증 %d", sheet.getSheetCode(), before, line.getCountedQty()))
                    .build());
            lowStockNotifier.notifyFell(sheet.getStore().getId(), ownerId, fell ? List.of(stock) : List.of());
        }
        log.info("[재고 실사] 영수증 정정: sheet={}, line={}, {} → {}, 상태={}, by={}",
                sheetId, lineId, before, line.getCountedQty(), sheet.getStatus(), ownerId);
        return getSheetForReview(ownerId, sheetId);
    }

    @Transactional
    public void reject(Long sheetId, Long ownerId, String reason) {
        StockCountSheet sheet = sheetRepository.findByIdWithLock(sheetId)
                .orElseThrow(() -> new InoutException(ErrorCode.STOCK_COUNT_SHEET_NOT_FOUND));
        User owner = loadUser(ownerId);
        assertSameStore(owner, sheet);
        sheet.reject(owner, reason.trim());
        if (sheet.getSubmittedBy() != null) {
            notifier.send(NotificationType.STOCK_COUNT_REJECTED, "재고 실사가 반려되었습니다 (" + sheet.getSheetCode() + ")",
                    "사유를 확인하고 다시 세어 제출해 주세요.", ownerId,
                    Target.user(sheet.getSubmittedBy().getId(), "/emp/stock-counts"));
        }
        log.info("[재고 실사] 반려: id={}", sheetId);
    }

    // ──────────────────────────────────────────────────────────────────

    private User loadUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
    }

    private static void assertSameStore(User user, StockCountSheet sheet) {
        if (!StoreStockService.storeIdOf(user).equals(sheet.getStore().getId())) {
            throw new InoutException(ErrorCode.CROSS_STORE_FORBIDDEN);
        }
    }
}
