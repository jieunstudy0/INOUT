package com.jstudy.inout.common.config.demo;

import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import com.jstudy.inout.stock.entity.ItemSupplyCost;
import com.jstudy.inout.stock.entity.StockReceivingHistory;
import com.jstudy.inout.stock.entity.Vendor;
import com.jstudy.inout.stock.entity.VendorType;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.ItemSupplyCostRepository;
import com.jstudy.inout.stock.repository.StockReceivingHistoryRepository;
import com.jstudy.inout.stock.repository.VendorRepository;
import jakarta.persistence.EntityManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 데모 공급처(공장 3곳·협력사 2곳)와 상품을 {@link DemoCatalog}에 맞춘다.
 * {@link #apply()}는 지금 DB를 지우지 않고 없는 공급처·상품만 더하고, 상품표에 있는 상품의 공급처만 바꾼다.
 * 재고 수량, 발주, 직접 등록한 상품·공급처는 건드리지 않으며, 여러 번 실행해도 결과가 같다.
 */
@Slf4j
@Component
@Profile({"local", "demo", "dev"})
@RequiredArgsConstructor
public class DemoSupplySetup {

    private final VendorRepository vendorRepository;
    private final ItemRepository itemRepository;
    private final ItemCategoryRepository categoryRepository;
    private final StockReceivingHistoryRepository receivingHistoryRepository;
    private final UserRepository userRepository;
    private final DemoProductImages images;
    private final EntityManager em;
    private final ItemSupplyCostRepository costRepository;

    public record Result(int newSuppliers, int newItems, int updatedItems, boolean retiredVendorRemoved) {
    }

    /** 분류별 공급처. factory가 있는 분류의 vendor는 공장이 못 만들 때 받는 곳이다 */
    record Suppliers(Map<String, Vendor> vendorByCategory, Map<String, Vendor> factoryByCategory, int created) {
        void assignTo(Item item, String category) {
            item.assignVendor(vendorByCategory.get(category));
            item.replaceBackupVendors(List.of());
            item.assignFactory(factoryByCategory.get(category));
        }
    }

    @Transactional
    @CacheEvict(value = {com.jstudy.inout.common.config.CacheConfig.STOCK_ALERTS, com.jstudy.inout.common.config.CacheConfig.STOCK_LIST,
            com.jstudy.inout.common.config.CacheConfig.DASHBOARD_SUMMARY}, allEntries = true)
    public Result apply() {
        User admin = userRepository.findAdminUsersSortedById(PageRequest.of(0, 1)).stream().findFirst()
                .orElseThrow(() -> new InoutException(ErrorCode.SYSTEM_ADMIN_MISSING));
        Suppliers suppliers = ensureSuppliers();
        Map<String, ItemCategory> categories = categoryRepository.findAll().stream()
                .collect(Collectors.toMap(ItemCategory::getCategoryName, Function.identity(), (a, b) -> a));
        Map<String, Item> existing = itemRepository.findAll().stream()
                .collect(Collectors.toMap(Item::getName, Function.identity(), (a, b) -> a));
        int created = 0;
        int updated = 0;
        for (DemoCatalog.Product pr : DemoCatalog.PRODUCTS) {
            Item item = existing.get(pr.name());
            if (item != null) {
                suppliers.assignTo(item, pr.category());
                ensureCosts(item, pr);
                updated++;
                continue;
            }
            item = Item.builder().name(pr.name())
                    .category(categories.computeIfAbsent(pr.category(), c -> categoryRepository.save(ItemCategory.builder().categoryName(c).build())))
                    .unitPrice(pr.price()).minStockLevel(pr.hqMin()).currentStock(pr.hqStock())
                    .unitDescription(pr.unit()).description(pr.description())
                    .imageUrl(images.write(pr.key(), pr.shape(), pr.label(), pr.color()))
                    .deleted(false).build();
            suppliers.assignTo(item, pr.category());
            itemRepository.save(item);
            ensureCosts(item, pr);
            if (pr.hqStock() > 0) {
                receivingHistoryRepository.save(StockReceivingHistory.builder().item(item).user(admin)
                        .receivingQuantity(pr.hqStock()).resultStock(pr.hqStock()).memo("상품 등록 첫 입고").build());
            }
            created++;
        }
        em.flush();
        Result result = new Result(suppliers.created(), created, updated, removeRetiredVendor());
        log.info("[데모 공급처] {}", result);
        return result;
    }

    /** 원가를 적지 않은 공급처만 데모 값으로 채운다. 재고 평균 원가도 비어 있을 때만 */
    void ensureCosts(Item item, DemoCatalog.Product product) {
        Set<Long> written = costRepository.findByItemIds(List.of(item.getItemId())).stream()
                .map(c -> c.getVendor().getId()).collect(Collectors.toSet());
        item.suppliers().stream().filter(v -> !written.contains(v.getId()))
                .forEach(v -> costRepository.save(new ItemSupplyCost(item, v, DemoCatalog.costOf(product, v.isFactory()))));
        if (item.getAverageCost() == null) {
            item.correctAverageCost(DemoCatalog.costOf(product, Vendor.isFactory(item.defaultSupplier())));
        }
    }

    public record CostResult(int items, int pastLines) {
    }

    /**
     * 상품표에 있는 상품의 원가와, 원가 없이 이미 나간 발주 품목의 원가를 데모 값으로 채운다. 적혀 있는 원가는 바꾸지 않는다.
     * 지난 기록의 원가는 지어낸 값이라 데모 자료에서만 쓴다. 실제 운영에서는 모르는 원가를 '원가 없음'으로 둔다.
     */
    @Transactional
    public CostResult fillCosts() {
        Map<String, DemoCatalog.Product> products = DemoCatalog.PRODUCTS.stream()
                .collect(Collectors.toMap(DemoCatalog.Product::name, Function.identity()));
        int items = 0;
        int lines = 0;
        for (Item item : itemRepository.findAll()) {
            DemoCatalog.Product pr = products.get(item.getName());
            if (pr == null) {
                continue;
            }
            ensureCosts(item, pr);
            em.flush();
            items++;
            lines += em.createQuery("UPDATE OrderDetail d SET d.unitCost = :cost WHERE d.item = :item AND d.unitCost IS NULL "
                            + "AND d.status = com.jstudy.inout.order.entity.OrderDetailStatus.APPROVED "
                            + "AND d.orderRequest.id IN (SELECT o.id FROM OrderRequest o WHERE o.orderType IS NULL "
                            + "OR o.orderType <> com.jstudy.inout.order.entity.OrderType.HQ_PURCHASE)")
                    .setParameter("cost", item.stockUnitCost()).setParameter("item", item).executeUpdate();
        }
        CostResult result = new CostResult(items, lines);
        log.info("[데모 원가] {}", result);
        return result;
    }

    /** 공장 3곳과 협력사 2곳. 같은 이름이 있으면 그대로 쓴다 (화면에서 고친 연락처·기간을 덮지 않게) */
    Suppliers ensureSuppliers() {
        int[] created = {0};
        Vendor packaging = ensure(DemoCatalog.PACKAGING_VENDOR, VendorType.SUPPLIER, created);
        Vendor food = ensure(DemoCatalog.FOOD_VENDOR, VendorType.SUPPLIER, created);
        Map<String, Vendor> vendors = new HashMap<>();
        DemoCatalog.PACKAGING_VENDOR.categories().forEach(c -> vendors.put(c, packaging));
        DemoCatalog.FOOD_VENDOR.categories().forEach(c -> vendors.put(c, food));
        Map<String, Vendor> factories = new HashMap<>();
        for (DemoCatalog.Supplier f : DemoCatalog.FACTORIES) {
            Vendor factory = ensure(f, VendorType.FACTORY, created);
            f.categories().forEach(c -> {
                factories.put(c, factory);
                vendors.put(c, food);
            });
        }
        return new Suppliers(vendors, factories, created[0]);
    }

    private Vendor ensure(DemoCatalog.Supplier s, VendorType type, int[] created) {
        return vendorRepository.findByName(s.name()).orElseGet(() -> {
            created[0]++;
            return vendorRepository.save(Vendor.builder().name(s.name()).phone(s.phone()).leadTimeDays(s.leadTimeDays()).type(type).build());
        });
    }

    /** 예전 데모 협력사는 상품과 발주가 하나도 가리키지 않을 때만 지운다 (지난 발주 기록이 깨지지 않게) */
    private boolean removeRetiredVendor() {
        Vendor retired = vendorRepository.findByName(DemoCatalog.RETIRED_VENDOR).orElse(null);
        if (retired == null) {
            return false;
        }
        long used = count("SELECT COUNT(i) FROM Item i WHERE i.vendor = :v OR i.factory = :v OR :v MEMBER OF i.backupVendors", retired)
                + count("SELECT COUNT(o) FROM OrderRequest o WHERE o.vendor = :v", retired);
        if (used > 0) {
            return false;
        }
        vendorRepository.delete(retired);
        return true;
    }

    private long count(String jpql, Vendor v) {
        return em.createQuery(jpql, Long.class).setParameter("v", v).getSingleResult();
    }
}
