package com.jstudy.inout.stock.service;

import java.util.List;
import org.springframework.data.domain.Pageable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.stream.Collectors;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.stock.dto.admin.*;
import com.jstudy.inout.stock.dto.emp.StockHistoryResponse;
import com.jstudy.inout.stock.entity.*;
import com.jstudy.inout.stock.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RequiredArgsConstructor
@Service
@Slf4j
@Transactional(readOnly = true)
public class StockAdmService {

    private final ItemRepository itemRepository;
    private final ItemCategoryRepository itemCategoryRepository;
    private final StockReceivingHistoryRepository receivingHistoryRepository;
    private final UserRepository userRepository;
    private final StockUsageHistoryRepository usageHistoryRepository;
    private final com.jstudy.inout.stock.repository.VendorRepository vendorRepository;


    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public Long registerStock(StockRegister stockRegister) {
        log.info("상품 등록 시도: name={}, categoryId={}", stockRegister.getName(), stockRegister.getCategoryId());
    
        ItemCategory category = itemCategoryRepository.findById(stockRegister.getCategoryId())
                .orElseThrow(() -> new InoutException(ErrorCode.CATEGORY_NOT_FOUND));

        if (itemRepository.existsByName(stockRegister.getName())) {
            throw new InoutException(ErrorCode.DUPLICATE_ITEM_NAME);
        }

        Item item = stockRegister.toEntity(category);
        // 먼저 다 읽고 검사한 뒤에 바꾼다 (협력사 자리에 공장, 공장 자리에 협력사는 거절)
        var primary = stockRegister.getVendorId() == null ? null : loadVendor(stockRegister.getVendorId(), false);
        var backups = stockRegister.getBackupVendorIds() == null ? null : loadVendors(stockRegister.getBackupVendorIds());
        var factory = stockRegister.getFactoryId() == null || stockRegister.getFactoryId() == 0 ? null
                : loadVendor(stockRegister.getFactoryId(), true);
        if (primary != null) {
            item.assignVendor(primary);
        }
        if (backups != null) {
            item.replaceBackupVendors(backups);
        }
        item.assignFactory(factory);
        Item savedItem = itemRepository.save(item);

        log.info("상품 등록 성공: id={}, name={}", savedItem.getItemId(), savedItem.getName());
        return savedItem.getItemId();
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public void updateStock(Long itemId, StockUpdate stockUpdate, Long userId) {
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));

        ItemCategory category = itemCategoryRepository.findById(stockUpdate.getCategoryId())
                .orElseThrow(() -> new InoutException(ErrorCode.CATEGORY_NOT_FOUND));

        item.updateInfo(
                stockUpdate.getName(),
                category,
                stockUpdate.getUnitPrice(),
                stockUpdate.getMinStockLevel(),
                stockUpdate.getUnitDescription(),
                stockUpdate.getDescription(),
                stockUpdate.getImageUrl()
        );
        // 먼저 다 읽고 검사한 뒤에 바꾼다 (협력사 자리에 공장, 공장 자리에 협력사는 거절)
        var primary = stockUpdate.getVendorId() == null ? null : loadVendor(stockUpdate.getVendorId(), false);
        var backups = stockUpdate.getBackupVendorIds() == null ? null : loadVendors(stockUpdate.getBackupVendorIds());
        Long factoryId = stockUpdate.getFactoryId();
        var factory = factoryId == null || factoryId == 0 ? null : loadVendor(factoryId, true);
        // 협력사는 보낸 경우에만 바꾼다 (null = 그대로)
        if (primary != null) {
            item.assignVendor(primary);
        }
        // 대체 협력사도 보낸 경우에만 바꾼다 (null = 그대로, 빈 목록 = 모두 지움)
        if (backups != null) {
            item.replaceBackupVendors(backups);
        }
        // 생산 공장: null = 그대로, 0 = 없앰
        if (factoryId != null) {
            item.assignFactory(factory);
        }
    }

    /** 협력사 하나를 읽고 종류를 확인한다. factory=true면 자체 공장만, false면 협력사만 */
    private com.jstudy.inout.stock.entity.Vendor loadVendor(Long id, boolean factory) {
        com.jstudy.inout.stock.entity.Vendor v = vendorRepository.findById(id)
                .orElseThrow(() -> new InoutException(ErrorCode.VENDOR_NOT_FOUND));
        if (v.isFactory() != factory) {
            throw new InoutException(ErrorCode.VENDOR_INVALID, factory
                    ? "'" + v.getName() + "'은(는) 협력사라 생산 공장으로 고를 수 없습니다."
                    : "'" + v.getName() + "'은(는) 자체 공장이라 협력사 자리에 고를 수 없습니다. 생산 공장으로 골라 주세요.");
        }
        return v;
    }

    /** 협력사 id들을 읽는다. 없는 id가 하나라도 있으면 아무것도 바꾸지 않고 거절한다. */
    private java.util.List<com.jstudy.inout.stock.entity.Vendor> loadVendors(java.util.List<Long> ids) {
        java.util.List<Long> unique = ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        java.util.List<com.jstudy.inout.stock.entity.Vendor> found = vendorRepository.findAllById(unique);
        if (found.size() != unique.size()) {
            throw new InoutException(ErrorCode.VENDOR_NOT_FOUND);
        }
        found.stream().filter(v -> v.isFactory()).findFirst().ifPresent(v -> {
            throw new InoutException(ErrorCode.VENDOR_INVALID,
                    "'" + v.getName() + "'은(는) 자체 공장이라 대체 협력사로 고를 수 없습니다. 생산 공장으로 골라 주세요.");
        });
        return found;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public void deleteStock(Long itemId) {
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));

        if (item.getDeleted()) {
            throw new InoutException(ErrorCode.ALREADY_DELETED);
        }

        item.delete();
    }


    @Transactional(readOnly = true)
    public Page<StockAdminResponse> getAdminStockList(String name, boolean deleted, Pageable pageable) {
        Page<Item> stockPage;

        if (StringUtils.hasText(name)) {          
            stockPage = itemRepository.findByNameContainingAndDeleted(name, deleted, pageable);
        } else {
            stockPage = itemRepository.findByDeleted(deleted, pageable);
        }

        return stockPage.map(StockAdminResponse::from);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public Long receiveStock(Long itemId, int quantity, Long userId, String memo) {
        Item item = itemRepository.findByIdWithLock(itemId)
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InoutException(ErrorCode.USER_NOT_FOUND));

        item.addStock(quantity);

        StockReceivingHistory history = StockReceivingHistory.builder()
                .item(item)
                .user(user)
                .receivingQuantity(quantity)
                .resultStock(item.getCurrentStock()) // 반영 후 최종 재고
                // 구매 발주 없이 늘린 입고는 이력에서 바로 구분되게 앞에 붙인다
                .memo(memo == null || memo.isBlank() ? "[기타 입고]" : "[기타 입고] " + memo.trim())
                .build();

        receivingHistoryRepository.save(history);
        return item.getItemId();
    }

    @Transactional(readOnly = true)
    public List<StockHistoryResponse> getUnifiedHistory(Long itemId, int page, int size) {
        return getAllHistoryForStats(itemId).stream()
                .skip((long) page * size)
                .limit(size)
                .collect(Collectors.toList());
    }

    private List<StockHistoryResponse> getAllHistoryForStats(Long itemId) {
        List<StockReceivingHistory> receiving = receivingHistoryRepository.findAllByItem_ItemId(itemId);
        List<StockUsageHistory> usage = usageHistoryRepository.findAllByItem_ItemId(itemId);

        List<StockHistoryResponse> combined = new ArrayList<>();
        receiving.forEach(r -> combined.add(StockHistoryResponse.from(r)));
        usage.forEach(u -> combined.add(StockHistoryResponse.from(u)));
        
        return combined.stream()
                .sorted(Comparator.comparing(StockHistoryResponse::getDate).reversed())
                .collect(Collectors.toList());
    }

    /** 상품 등록·수정 화면의 카테고리 선택 목록 */
    public List<CategoryOption> getCategories() {
        return itemCategoryRepository.findAll().stream()
                .sorted(Comparator.comparing(ItemCategory::getCategoryId))
                .map(c -> new CategoryOption(c.getCategoryId(), c.getCategoryName()))
                .toList();
    }

    public record CategoryOption(Integer categoryId, String name) {
    }

    @Cacheable(value = CacheConfig.STOCK_ALERTS, key = "'lowStock'")
    public List<StockAdminResponse> getLowStockAlerts() {
        return itemRepository.findLowStockItems().stream()
                .map(StockAdminResponse::from)
                .collect(Collectors.toList());
    }

    @Cacheable(value = CacheConfig.STOCK_ALERTS, key = "'outOfStock'")
    public List<StockAdminResponse> getOutOfStockItems() {
        return itemRepository.findOutOfStockItems().stream()
                .map(StockAdminResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public StockDetailResponse getStockDetail(Long itemId, int page, int size) {
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));

        List<StockHistoryResponse> allHistory = getAllHistoryForStats(itemId);

        List<StockHistoryResponse> pagedHistory = allHistory.stream()
                .skip((long) page * size)
                .limit(size)
                .collect(Collectors.toList());

        String status = "정상";
        if (item.getCurrentStock() == 0) status = "품절";
        else if (item.getCurrentStock() <= item.getMinStockLevel()) status = "저재고";

        return StockDetailResponse.builder()
                .itemId(item.getItemId())
                .itemName(item.getName())
                .categoryName(item.getCategory() != null ? item.getCategory().getCategoryName() : "미지정")
                .categoryId(item.getCategory() != null ? item.getCategory().getCategoryId() : null)
                .unitPrice(item.getUnitPrice())
                .unitDescription(item.getUnitDescription())
                .description(item.getDescription())
                .imageUrl(item.getImageUrl())
                .vendorId(item.getVendor() != null ? item.getVendor().getId() : null)
                .vendorName(com.jstudy.inout.stock.entity.Vendor.nameOf(item.getVendor()))
                .backupVendorIds(item.getBackupVendors().stream().map(com.jstudy.inout.stock.entity.Vendor::getId).sorted().toList())
                .factoryId(item.getFactory() == null ? null : item.getFactory().getId())
                .factoryName(item.getFactory() == null ? null : item.getFactory().getName())
                .leadTimeDays(item.leadTimeDays())
                .deleted(item.getDeleted())
                .currentStock(item.getCurrentStock())
                .minStockLevel(item.getMinStockLevel())
                .status(status)
                .history(pagedHistory)         
                .totalReceived(allHistory.stream() 
                        .filter(h -> h.getType().equals("입고"))
                        .mapToLong(StockHistoryResponse::getQuantity)
                        .sum())
                .totalUsed(allHistory.stream()  
                        .filter(h -> h.getType().equals("사용"))
                        .mapToLong(h -> Math.abs(h.getQuantity()))
                        .sum())
                .build();
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(value = CacheConfig.STOCK_ALERTS, allEntries = true),
            @CacheEvict(value = CacheConfig.STOCK_LIST, allEntries = true),
            @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    })
    public void adjustStock(Long adminId, StockAdmRequest request) {
        Item item = itemRepository.findByIdWithLock(request.getItemId())
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));

        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));

        int diff = request.getActualStock() - item.getCurrentStock();

        if (diff == 0) {
            return; 
        }

        if (diff > 0) {
            StockReceivingHistory receiving = StockReceivingHistory.builder()
                    .item(item)
                    .user(admin)
                    .receivingQuantity(diff)
                    .resultStock(request.getActualStock())
                    .memo("[재고조정] " + request.getReason())
                    .build();

            receivingHistoryRepository.save(receiving);
            item.addStock(diff);

        } else {
            int usageQuantity = Math.abs(diff);

            StockUsageHistory usage = StockUsageHistory.builder()
                    .item(item)
                    .user(admin)
                    .usageQuantity(usageQuantity)
                    .resultStock(request.getActualStock())
                    .memo("[재고조정] " + request.getReason())
                    .build();

            usageHistoryRepository.save(usage);
            item.removeStock(usageQuantity);
        }
    }
}