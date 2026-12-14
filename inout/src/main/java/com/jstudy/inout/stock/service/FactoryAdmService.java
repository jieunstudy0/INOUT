package com.jstudy.inout.stock.service;

import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.stock.dto.admin.FactoryDtos;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.Vendor;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.VendorRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * [상품·재고 › 공장] — 공장 쪽에서 생산 상품과 진행 중인 생산 요청을 본다.
 * 상품의 생산 공장은 {@code Item.factory} 하나뿐이라, 상품 상세에서 고치든 여기서 고치든 같은 값이 바뀐다 (상품 하나에 공장 하나).
 * 생산 요청 작성과 단계 처리는 [입고]의 화면과 서비스를 그대로 쓴다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FactoryAdmService {

    private final VendorRepository vendorRepository;
    private final ItemRepository itemRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final EntityManager entityManager;

    public FactoryDtos.Overview overview() {
        LocalDate today = LocalDate.now();
        Map<Long, Integer> onOrder = new HashMap<>();
        for (Object[] row : orderDetailRepository.sumOnOrderHqPurchaseByItem()) {
            onOrder.put(((Number) row[0]).longValue(), ((Number) row[1]).intValue());
        }
        return new FactoryDtos.Overview(
                vendorRepository.findAllByOrderByNameAsc().stream().filter(v -> v.isFactory())
                        .map(f -> new FactoryDtos.Factory(f.getId(), f.getName(), f.getPhone(), Vendor.leadTimeOf(f),
                                f.isPaused(), f.getPauseReason(), f.getResumeDate())).toList(),
                orderRequestRepository.findOpenProductionRequests().stream().filter(OrderRequest::isProductionOpen).map(o -> toOpenRequest(o, today))
                        .sorted(Comparator.comparing(FactoryDtos.OpenRequest::expectedDate).thenComparing(FactoryDtos.OpenRequest::orderId)).toList(),
                itemRepository.findAllActiveWithFactory().stream().filter(i -> i.getFactory() != null)
                        .map(i -> toProductionItem(i, Math.max(0, onOrder.getOrDefault(i.getItemId(), 0)))).toList());
    }

    /** 이 공장에 아직 연결되지 않은 활성 상품 */
    public List<FactoryDtos.Candidate> candidates(Long factoryId) {
        getFactory(factoryId);
        return itemRepository.findAllActiveWithFactory().stream().filter(i -> !madeAt(i, factoryId))
                .map(i -> new FactoryDtos.Candidate(i.getItemId(), i.getName(), i.getCategory().getCategoryName(),
                        i.getFactory() == null ? null : i.getFactory().getId(),
                        i.getFactory() == null ? null : i.getFactory().getName()))
                .toList();
    }

    @Transactional
    public void update(Long factoryId, FactoryDtos.UpdateRequest request) {
        Vendor factory = getFactory(factoryId);
        String name = request.name().trim();
        if (!name.equals(factory.getName()) && vendorRepository.existsByName(name)) {
            throw new InoutException(ErrorCode.VENDOR_DUPLICATE);
        }
        factory.updateInfo(name, request.phone() == null || request.phone().isBlank() ? null : request.phone().trim(), request.leadTimeDays());
    }

    /** 생산 중단: 새 입고 요청과 AI 제안의 기본 공급처가 주 협력사로 바뀐다. 이미 낸 요청은 그대로 두고 사람이 정한다 */
    @Transactional
    public void pause(Long factoryId, FactoryDtos.PauseRequest request) {
        Vendor factory = getFactory(factoryId);
        if (factory.isPaused()) {
            throw new InoutException(ErrorCode.VENDOR_INVALID, "이미 생산 중단 중인 공장입니다. 새로고침 후 다시 확인해 주세요.");
        }
        if (request.resumeDate() != null && request.resumeDate().isBefore(LocalDate.now())) {
            throw new InoutException(ErrorCode.VENDOR_INVALID, "재개 예정일은 오늘 이후로 골라 주세요.");
        }
        factory.pause(request.reason().trim(), request.resumeDate(), java.time.LocalDateTime.now());
    }

    @Transactional
    public void resume(Long factoryId) {
        getFactory(factoryId).resume();
    }

    /** 고른 상품을 이 공장에 연결한다. 하나라도 안 되면 아무것도 바꾸지 않는다. */
    @Transactional
    public void connectItems(Long factoryId, FactoryDtos.ItemsRequest request) {
        Vendor factory = getFactory(factoryId);
        List<Item> items = lockItems(request.itemIds());
        for (Item item : items) {
            if (Boolean.TRUE.equals(item.getDeleted())) {
                throw new InoutException(ErrorCode.VENDOR_INVALID, "'" + item.getName() + "'은(는) 비활성 상품이라 연결할 수 없습니다.");
            }
            if (item.getFactory() != null && !madeAt(item, factoryId) && !Boolean.TRUE.equals(request.allowMove())) {
                throw new InoutException(ErrorCode.VENDOR_INVALID, "'" + item.getName() + "'은(는) 이미 '" + item.getFactory().getName()
                        + "'에 연결되어 있습니다. 새로고침 후 다시 확인해 주세요.");
            }
        }
        items.forEach(i -> i.assignFactory(factory));
    }

    /** 고른 상품의 연결을 푼다. 그사이 다른 공장으로 옮겨진 상품은 건드리지 않는다. 이미 낸 생산 요청은 그대로 진행된다. */
    @Transactional
    public void disconnectItems(Long factoryId, FactoryDtos.ItemsRequest request) {
        getFactory(factoryId);
        lockItems(request.itemIds()).stream().filter(i -> madeAt(i, factoryId)).forEach(i -> i.assignFactory(null));
    }

    /** 데드락을 피하려고 상품 id 오름차순으로 잠그고, 잠근 뒤 최신 값을 다시 읽는다 (같은 행의 재고 수량을 예전 값으로 덮지 않게) */
    private List<Item> lockItems(List<Long> itemIds) {
        List<Item> items = new ArrayList<>();
        for (Long id : itemIds.stream().distinct().sorted().toList()) {
            Item item = itemRepository.findByIdWithLock(id).orElseThrow(() -> new InoutException(ErrorCode.ITEM_NOT_FOUND));
            entityManager.refresh(item, LockModeType.PESSIMISTIC_WRITE);
            items.add(item);
        }
        return items;
    }

    private Vendor getFactory(Long id) {
        return vendorRepository.findById(id).filter(v -> v.isFactory())
                .orElseThrow(() -> new InoutException(ErrorCode.VENDOR_NOT_FOUND, "공장 정보를 찾을 수 없습니다."));
    }

    private static boolean madeAt(Item item, Long factoryId) {
        return item.getFactory() != null && item.getFactory().getId().equals(factoryId);
    }

    private static FactoryDtos.ProductionItem toProductionItem(Item i, int onOrder) {
        int stock = i.getCurrentStock() == null ? 0 : i.getCurrentStock();
        int min = i.getMinStockLevel() == null ? 0 : i.getMinStockLevel();
        return new FactoryDtos.ProductionItem(i.getItemId(), i.getName(), i.getCategory().getCategoryName(),
                i.getFactory().getId(), i.getFactory().getName(), stock, min, onOrder, stock + onOrder <= min);
    }

    private static FactoryDtos.OpenRequest toOpenRequest(OrderRequest o, LocalDate today) {
        LocalDate expected = o.expectedInboundAt().toLocalDate();
        return new FactoryDtos.OpenRequest(o.getId(), o.getVendor().getId(), o.getVendor().getName(), o.getProductionStage(),
                expected, (int) ChronoUnit.DAYS.between(today, expected),
                o.getOrderDetails().stream().filter(d -> d.getStatus() == OrderDetailStatus.APPROVED)
                        .map(d -> new FactoryDtos.Line(d.getOrderDetailId(), d.getItem().getName(), d.getRequestQuantity(),
                                d.inboundRemaining(), d.getLineNote())).toList());
    }
}
