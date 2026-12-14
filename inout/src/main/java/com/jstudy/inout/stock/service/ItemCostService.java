package com.jstudy.inout.stock.service;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.stock.dto.admin.ItemCostDtos.Row;
import com.jstudy.inout.stock.dto.admin.ItemCostDtos.SaveRequest;
import com.jstudy.inout.stock.dto.admin.ItemCostDtos.SupplierCost;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemSupplyCost;
import com.jstudy.inout.stock.entity.Vendor;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.ItemSupplyCostRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 상품 원가: 공급처마다 다른 매입가·생산 원가와, 지금 재고의 평균 원가.
 * 평균 원가는 물건을 받을 때 {@link Item#receiveStock}이 다시 계산한다. 여기서는 처음 정하거나 바로잡기만 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ItemCostService {

    private final ItemRepository itemRepository;
    private final ItemSupplyCostRepository costRepository;
    private final EntityManager entityManager;

    /** 상품과 공급처로 찾는 지금 원가. 적지 않았으면 null */
    public record Costs(Map<Long, Map<Long, Long>> byItemAndVendor) {
        public Long of(Item item, Vendor vendor) {
            return vendor == null ? null : byItemAndVendor.getOrDefault(item.getItemId(), Map.of()).get(vendor.getId());
        }
    }

    public Costs costsOf(Collection<Item> items) {
        Map<Long, Map<Long, Long>> result = new HashMap<>();
        if (!items.isEmpty()) {
            costRepository.findByItemIds(items.stream().map(Item::getItemId).toList()).forEach(c ->
                    result.computeIfAbsent(c.getItem().getItemId(), k -> new HashMap<>()).put(c.getVendor().getId(), c.getUnitCost()));
        }
        return new Costs(result);
    }

    public List<Row> getRows() {
        List<Item> items = itemRepository.findAllActiveWithVendor();
        Costs costs = costsOf(items);
        return items.stream().map(i -> toRow(i, costs)).toList();
    }

    @Transactional
    public Row save(Long itemId, SaveRequest request, Long adminId) {
        // 입고가 평균 원가를 다시 계산하는 중이면 끝날 때까지 기다렸다가 최신 값을 읽는다
        Item item = itemRepository.findByIdWithLock(itemId).filter(i -> !Boolean.TRUE.equals(i.getDeleted()))
                .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));
        entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);

        Map<Long, Vendor> suppliers = item.suppliers().stream().collect(Collectors.toMap(Vendor::getId, Function.identity()));
        Set<Long> seen = new HashSet<>();
        for (SaveRequest.Cost cost : request.costs()) {
            if (!suppliers.containsKey(cost.vendorId())) {
                throw new InoutException(ErrorCode.VENDOR_INVALID, "'" + item.getName() + "'을(를) 들여오는 공급처가 아닙니다. 화면을 새로 열어 주세요.");
            }
            if (!seen.add(cost.vendorId())) {
                throw new InoutException(ErrorCode.VENDOR_INVALID, "같은 공급처가 두 번 들어 있습니다.");
            }
        }

        Map<Long, ItemSupplyCost> saved = costRepository.findByItemIds(List.of(itemId)).stream()
                .collect(Collectors.toMap(c -> c.getVendor().getId(), Function.identity()));
        for (SaveRequest.Cost cost : request.costs()) {
            ItemSupplyCost before = saved.get(cost.vendorId());
            if (cost.unitCost() == null) {
                if (before != null) {
                    costRepository.delete(before);
                }
            } else if (before == null) {
                costRepository.save(new ItemSupplyCost(item, suppliers.get(cost.vendorId()), cost.unitCost()));
            } else {
                before.changeUnitCost(cost.unitCost());
            }
        }
        costRepository.flush();

        Costs costs = costsOf(List.of(item));
        if (request.stockCost() != null) {
            item.correctAverageCost(request.stockCost());
        } else if (item.getAverageCost() == null) {
            // 처음 적는 원가: 이미 있던 재고가 얼마였는지 모르므로 기본 공급처의 값으로 시작한다
            item.suppliers().stream().map(v -> costs.of(item, v)).filter(java.util.Objects::nonNull).findFirst()
                    .ifPresent(item::correctAverageCost);
        }
        log.info("[원가] '{}' 공급처별 {}, 재고 평균 {}, by={}", item.getName(),
                costs.byItemAndVendor().getOrDefault(itemId, Map.of()), item.getAverageCost(), adminId);
        return toRow(item, costs);
    }

    private static Row toRow(Item i, Costs costs) {
        return new Row(i.getItemId(), i.getName(), i.getUnitDescription(), i.getCategory().getCategoryName(), i.getUnitPrice(),
                i.getCurrentStock() == null ? 0 : i.getCurrentStock(), i.stockUnitCost(),
                i.suppliers().stream().map(v -> new SupplierCost(v.getId(), v.getName(), v.isFactory(), costs.of(i, v))).toList());
    }
}
