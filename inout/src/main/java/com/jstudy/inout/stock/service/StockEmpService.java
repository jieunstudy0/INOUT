package com.jstudy.inout.stock.service;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.transaction.annotation.Transactional;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.dto.emp.AiStockSuggestionResponse;
import com.jstudy.inout.stock.dto.emp.ItemResponse;
import com.jstudy.inout.stock.dto.emp.StockHistoryResponse;
import com.jstudy.inout.stock.dto.emp.StockUserDetailResponse;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.StockReceivingHistory;
import com.jstudy.inout.stock.entity.StockUsageHistory;
import com.jstudy.inout.stock.entity.StoreStock;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockReceivingHistoryRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockHistoryRepository;
import com.jstudy.inout.stock.repository.StoreStockRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional
public class StockEmpService {

    /** 추천에서 사용 속도를 보는 기간과, 며칠 안에 떨어지면 추천할지 */
    private static final int USE_DAYS = 7;
    private static final int RUN_OUT_DAYS = 3;

    private final ItemRepository itemRepository;
    private final StockUsageHistoryRepository usageHistoryRepository;
    private final UserRepository userRepository;
    private final StockReceivingHistoryRepository receivingHistoryRepository;
    private final StoreStockRepository storeStockRepository;
    private final StoreStockHistoryRepository storeStockHistoryRepository;
    private final OrderRequestRepository orderRequestRepository;

    @Transactional(readOnly = true)
    public Page<ItemResponse> getEmployeeStockList(String name, Pageable pageable) {
        Page<Item> stockPage;

        if (StringUtils.hasText(name)) { 
            stockPage = itemRepository.findByNameContainingAndDeleted(name, false, pageable);
        } else {
            stockPage = itemRepository.findByDeleted(false, pageable); 
        }

        return stockPage.map(ItemResponse::from); 
    }
    

    public StockUserDetailResponse getEmployeeStockDetail(Long itemId) {
       
        Item item = itemRepository.findByItemIdAndDeletedFalse(itemId)
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND, "존재하지 않거나 삭제된 상품입니다."));


        return StockUserDetailResponse.from(item);
    }

    @Transactional(readOnly = true)
    public List<StockHistoryResponse> getMyStoreHistory(Long userId) {

        List<StockReceivingHistory> receiving = receivingHistoryRepository.findAllByUser_Id(userId);
        
        List<StockUsageHistory> usage = usageHistoryRepository.findAllByUser_Id(userId);

        List<StockHistoryResponse> combined = new ArrayList<>();

        receiving.forEach(r -> combined.add(StockHistoryResponse.from(r)));
        usage.forEach(u -> combined.add(StockHistoryResponse.from(u)));

        return combined.stream()
                .sorted(Comparator.comparing(StockHistoryResponse::getDate).reversed())
                .collect(Collectors.toList());
    }
    

    @Transactional(readOnly = true)
    public List<StockHistoryResponse> getStoreHistory(Long storeId) {
        List<StockReceivingHistory> receiving = 
            receivingHistoryRepository.findAllByUser_Store_Id(storeId);
        
        List<StockUsageHistory> usage = 
            usageHistoryRepository.findAllByUser_Store_Id(storeId);

        List<StockHistoryResponse> combined = new ArrayList<>();
        
        receiving.forEach(r -> combined.add(StockHistoryResponse.from(r)));
        usage.forEach(u -> combined.add(StockHistoryResponse.from(u)));

        return combined.stream()
                .sorted(Comparator.comparing(StockHistoryResponse::getDate).reversed())
                .collect(Collectors.toList());
    }

    /**
     * 우리 매장에 곧 떨어질 상품과 추천 수량. Gemini를 부르지 않고 코드가 계산한다.
     * 매장 재고와 아직 받지 않은 발주를 더한 수량이 안전재고 이하이거나, 최근 7일 사용 속도로 3일 안에 떨어지면 추천한다.
     * 안전재고에 7일치 사용량을 더한 만큼까지만 채우고, 본사에 남은 수량을 넘지 않는다 (넘으면 발주가 거절된다).
     */
    @Transactional(readOnly = true)
    public List<AiStockSuggestionResponse> getAiStockSuggestions(Long userId, int limit) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));
        Long storeId = StoreStockService.storeIdOf(user);
        LocalDateTime now = LocalDateTime.now();
        Map<Long, Integer> usedByItem = toQuantityMap(
                storeStockHistoryRepository.sumUsedByItem(storeId, now.minusDays(USE_DAYS)));
        Map<Long, Integer> incomingByItem = toQuantityMap(
                orderRequestRepository.sumOpenOrderQuantityByItem(storeId, now.minusDays(Delivery.RECEIPT_WINDOW_DAYS)));

        return storeStockRepository.findAllByStoreWithItem(storeId).stream()
                .map(stock -> suggest(stock, usedByItem.getOrDefault(stock.getItem().getItemId(), 0),
                        incomingByItem.getOrDefault(stock.getItem().getItemId(), 0)))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(AiStockSuggestionResponse::getCurrentStock)
                        .thenComparing(AiStockSuggestionResponse::getRecentUsedQty, Comparator.reverseOrder()))
                .limit(Math.max(1, limit))
                .toList();
    }

    /** 추천할 것이 없으면 null */
    private static AiStockSuggestionResponse suggest(StoreStock stock, int used, int incoming) {
        Item item = stock.getItem();
        int min = stock.getMinStockLevel();
        int expected = stock.getQuantity() + incoming;
        boolean runsOutSoon = used > 0 && expected * USE_DAYS <= used * RUN_OUT_DAYS;
        if (expected > min && !runsOutSoon) {
            return null;
        }
        int target = min + Math.max(1, used);   // 사용 기록이 없으면 안전재고를 1개 넘길 만큼만
        int hqStock = item.getCurrentStock() == null ? 0 : item.getCurrentStock();
        int recommended = Math.min(target - expected, hqStock);
        if (recommended <= 0) {
            return null;
        }
        return AiStockSuggestionResponse.builder()
                .itemId(item.getItemId())
                .itemName(item.getName())
                .currentStock(stock.getQuantity())
                .minStockLevel(min)
                .incomingQty(incoming)
                .recommendQty(recommended)
                .reason(reasonOf(stock.getQuantity(), min, used, target - expected > hqStock ? hqStock : null))
                .unitPrice(item.getUnitPrice())
                .recentUsedQty(used)
                .build();
    }

    /** @param hqLimit 본사 재고가 모자라 줄인 경우 본사에 남은 수량, 아니면 null */
    private static String reasonOf(int quantity, int min, int used, Integer hqLimit) {
        String reason;
        if (quantity <= 0) {
            reason = "우리 매장에 다 떨어졌습니다.";
        } else if (quantity <= min) {
            reason = "안전재고 이하로 내려갔습니다.";
        } else {
            reason = "최근 " + USE_DAYS + "일 동안 " + used + "개를 써서 곧 떨어집니다.";
        }
        return hqLimit == null ? reason : reason + " 본사에 남은 " + hqLimit + "개까지만 추천합니다.";
    }

    private static Map<Long, Integer> toQuantityMap(List<Object[]> rows) {
        return rows.stream().collect(Collectors.toMap(r -> (Long) r[0], r -> ((Number) r[1]).intValue()));
    }
}
