package com.jstudy.inout.order.service;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.config.CacheConfig;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.dto.HqPurchaseDtos.CreateRequest;
import com.jstudy.inout.order.dto.HqPurchaseDtos.CreateResult;
import com.jstudy.inout.order.dto.HqPurchaseDtos.ItemOption;
import com.jstudy.inout.order.dto.HqPurchaseDtos.VendorOption;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.entity.OrderType;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.Vendor;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.VendorRepository;
import com.jstudy.inout.stock.service.ItemCostService;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * [상품·재고 › 입고]에서 본사 구매 담당자가 입고 요청(협력사 구매 발주)을 직접 쓴다.
 * AI 초안은 "제안 → 본사 승인"을 거치지만, 직접 쓴 요청은 쓴 사람이 곧 결정한 사람이라 만들자마자 공장·협력사에 보낸 것으로 둔다.
 * 그 뒤는 AI 초안과 똑같다: 협력사 수락(공장은 생산 시작) → 본사 창고로 배송 → [입고 검수]에서 받은 만큼 본사 재고 +.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class HqPurchaseService {

    private final ItemRepository itemRepository;
    private final VendorRepository vendorRepository;
    private final UserRepository userRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final ItemCostService itemCostService;

    /** 입고 요청 작성 화면의 상품 고르기 목록: 활성 상품 + 협력사 + 창고 재고 + 이미 주문 중인 수량 */
    public List<ItemOption> getPurchasableItems() {
        Map<Long, Integer> onOrder = new HashMap<>();
        for (Object[] row : orderDetailRepository.sumOnOrderHqPurchaseByItem()) {
            onOrder.put(((Number) row[0]).longValue(), ((Number) row[1]).intValue());
        }
        List<Item> all = itemRepository.findAllActiveWithVendor();
        ItemCostService.Costs costs = itemCostService.costsOf(all);
        return all.stream()
                .map(item -> new ItemOption(
                        item.getItemId(), item.getName(), item.getUnitDescription(),
                        item.getCurrentStock() == null ? 0 : item.getCurrentStock(),
                        item.getMinStockLevel() == null ? 0 : item.getMinStockLevel(),
                        Math.max(0, onOrder.getOrDefault(item.getItemId(), 0)),
                        vendorOptions(item, costs)))
                .toList();
    }

    /** 맨 앞이 기본 공급처: 생산 공장 → 주 협력사 → 대체 협력사(빠른 순). 생산 중단 중인 공장은 맨 끝 */
    static List<VendorOption> vendorOptions(Item item, ItemCostService.Costs costs) {
        List<VendorOption> result = new java.util.ArrayList<>();
        Vendor primary = item.getVendor();
        result.add(new VendorOption(primary == null ? null : primary.getId(), Vendor.nameOf(primary), Vendor.leadTimeOf(primary), true, false, false,
                costs.of(item, primary)));
        item.getBackupVendors().stream()
                .sorted(java.util.Comparator.comparingInt(Vendor::leadTimeOf).thenComparing(Vendor::getName))
                .forEach(v -> result.add(new VendorOption(v.getId(), v.getName(), Vendor.leadTimeOf(v), false, false, false, costs.of(item, v))));
        Vendor factory = item.getFactory();
        if (factory != null) {
            result.add(factory.isPaused() ? result.size() : 0,
                    new VendorOption(factory.getId(), factory.getName(), Vendor.leadTimeOf(factory), false, true, factory.isPaused(),
                            costs.of(item, factory)));
        }
        return result;
    }

    /**
     * 입고 요청을 직접 만든다. 모든 줄을 먼저 검사하고, 전부 통과했을 때만 저장한다.
     * - 상품마다 주 협력사나 대체 협력사 중에서 고른다 (그 상품을 팔지 않는 협력사는 거절)
     * - 고른 협력사가 다르면 협력사마다 입고 요청을 하나씩 만든다 (실제 구매 발주는 협력사마다 따로 나간다)
     * - 같은 상품 두 번, 비활성·없는 상품, 1개 미만은 거절
     */
    @Transactional
    @CacheEvict(value = CacheConfig.DASHBOARD_SUMMARY, allEntries = true)
    public CreateResult createManual(Long adminId, CreateRequest request) {
        User admin = userRepository.findById(adminId)
                .orElseThrow(() -> new InoutException(ErrorCode.ADMIN_NOT_FOUND));

        // 1) 검사 — 줄마다 상품과 살 협력사를 정한다
        Set<Long> seen = new HashSet<>();
        Map<Long, Item> items = new HashMap<>();
        Map<Long, Vendor> vendorByLine = new HashMap<>();   // itemId → 고른 협력사(null = 기본 협력사)
        for (CreateRequest.Line line : request.items()) {
            if (!seen.add(line.itemId())) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID, "같은 상품이 두 번 들어 있습니다. 수량을 합쳐 한 줄로 적어 주세요.");
            }
            Item item = itemRepository.findById(line.itemId())
                    .orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));
            if (Boolean.TRUE.equals(item.getDeleted())) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID, "'" + item.getName() + "'은(는) 비활성 상품이라 주문할 수 없습니다.");
            }
            if (!item.canBuyFrom(line.vendorId())) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID,
                        "'" + item.getName() + "'은(는) 고른 협력사에서 살 수 없습니다. 주 협력사나 대체 협력사 중에서 골라 주세요.");
            }
            Vendor chosen = line.vendorId() == null ? item.getVendor()
                    : vendorRepository.findById(line.vendorId())
                            .orElseThrow(() -> new InoutException(ErrorCode.VENDOR_NOT_FOUND));
            if (Vendor.isFactory(chosen) && chosen.isPaused()) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID,
                        "'" + chosen.getName() + "'은(는) 생산 중단 중이라 생산 요청을 낼 수 없습니다. 협력사를 골라 주세요.");
            }
            items.put(line.itemId(), item);
            vendorByLine.put(line.itemId(), chosen);
        }

        Map<Long, List<CreateRequest.Line>> byVendor = new java.util.LinkedHashMap<>();   // 협력사 id(null = 기본) → 줄들
        Map<Long, Vendor> vendors = new HashMap<>();
        for (CreateRequest.Line line : request.items()) {
            Vendor v = vendorByLine.get(line.itemId());
            Long key = v == null ? null : v.getId();
            vendors.putIfAbsent(key, v);
            byVendor.computeIfAbsent(key, k -> new java.util.ArrayList<>()).add(line);
        }

        // 희망 입고일 — 이 요청에 있는 협력사만, 그 협력사의 입고 기간보다 이르면 거절
        Map<Long, java.time.LocalDate> desiredByVendor = new HashMap<>();
        java.time.LocalDate today = java.time.LocalDate.now();
        for (CreateRequest.Schedule schedule : request.schedules() == null ? List.<CreateRequest.Schedule>of() : request.schedules()) {
            if (!byVendor.containsKey(schedule.vendorId())) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID, "희망 입고일을 정한 협력사가 이 입고 요청에 없습니다.");
            }
            Vendor v = vendors.get(schedule.vendorId());
            java.time.LocalDate earliest = earliestInboundDate(v, today);
            if (schedule.desiredDate().isBefore(earliest)) {
                throw new InoutException(ErrorCode.HQ_PURCHASE_INVALID,
                        Vendor.nameOf(v) + "는 입고까지 " + Vendor.leadTimeOf(v) + "일이 걸려 " + earliest + "부터 고를 수 있습니다.");
            }
            desiredByVendor.put(schedule.vendorId(), schedule.desiredDate());
        }

        // 2) 저장 — 협력사별로 묶어 하나씩. 협력사 수락(공장은 생산 시작)을 기다린다
        com.jstudy.inout.order.entity.InboundPurpose purpose = request.purpose() == null
                ? com.jstudy.inout.order.entity.InboundPurpose.REGULAR : request.purpose();
        boolean allowPartial = !Boolean.FALSE.equals(request.allowPartial());
        String note = request.memo() == null || request.memo().isBlank() ? "" : " " + request.memo().trim();
        List<Long> created = new java.util.ArrayList<>();
        for (Map.Entry<Long, List<CreateRequest.Line>> group : byVendor.entrySet()) {
            Vendor v = vendors.get(group.getKey());
            // 공장에 보내는 건 구매 발주가 아니라 생산 요청 — 메모 머리로 구분해 기록에서도 바로 보이게
            String memo = (Vendor.isFactory(v) ? "[생산 요청]" : "[직접 작성]") + note;
            created.add(saveOne(admin, v, group.getValue(), items, memo,
                    purpose, desiredByVendor.get(group.getKey()), allowPartial));
        }
        return new CreateResult(created);
    }

    /** 가장 빠른 입고일 = 오늘 + 협력사 입고 기간 */
    static java.time.LocalDate earliestInboundDate(Vendor vendor, java.time.LocalDate today) {
        return today.plusDays(Vendor.leadTimeOf(vendor));
    }

    private Long saveOne(User admin, Vendor vendor, List<CreateRequest.Line> lines, Map<Long, Item> items, String memo,
                         com.jstudy.inout.order.entity.InboundPurpose purpose, java.time.LocalDate desiredDate, boolean allowPartial) {
        long total = 0L;
        for (CreateRequest.Line line : lines) {
            total += (long) line.quantity() * items.get(line.itemId()).getUnitPrice();
        }
        LocalDateTime now = LocalDateTime.now();
        ItemCostService.Costs costs = itemCostService.costsOf(items.values());
        OrderRequest order = OrderRequest.builder()
                .requestUser(admin)
                .status(OrderStatus.APPROVED)
                .orderType(OrderType.HQ_PURCHASE)
                .vendor(vendor)
                .totalPrice(total)
                .requestDate(now)
                .memo(memo)
                .inboundPurpose(purpose)
                .desiredInboundDate(desiredDate)
                .allowPartialInbound(allowPartial)
                .productionStage(Vendor.isFactory(vendor) ? com.jstudy.inout.order.entity.ProductionStage.WAITING : null)
                .receiverName("미정").receiverPhone("미정").destinationAddress("미정")
                .build();
        for (CreateRequest.Line line : lines) {
            Item item = items.get(line.itemId());
            order.getOrderDetails().add(OrderDetail.builder()
                    .orderRequest(order)
                    .item(item)
                    .requestQuantity(line.quantity())
                    .itemPriceSnapshot(item.getUnitPrice())
                    .unitCost(costs.of(item, vendor))
                    .status(OrderDetailStatus.APPROVED)
                    .isAiSuggested(false)
                    .lineNote(line.note() == null || line.note().isBlank() ? null : line.note().trim())
                    .build());
        }
        order.prepareHqPurchaseSnapshot();   // 받는 곳 = 본사 중앙창고, 메모에 [공급처:…]
        order.assignProcessUser(admin);
        order.updateProcessDate(now);
        orderRequestRepository.save(order);
        log.info("[입고 요청] 직접 작성: #{} {} 품목 {}개, 합계 {}원, by={}",
                order.getId(), Vendor.nameOf(vendor), lines.size(), String.format("%,d", total), admin.getId());
        return order.getId();
    }
}
