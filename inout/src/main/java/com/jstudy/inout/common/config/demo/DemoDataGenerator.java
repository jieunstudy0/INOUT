package com.jstudy.inout.common.config.demo;

import com.jstudy.inout.payment.entity.DepositSource;
import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.entity.UserStatus;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.delivery.entity.Delivery;
import com.jstudy.inout.delivery.entity.DeliveryStatus;
import com.jstudy.inout.delivery.repository.DeliveryRepository;
import com.jstudy.inout.delivery.service.DeliveryService;
import com.jstudy.inout.inquiry.dto.CommentCreateRequest;
import com.jstudy.inout.inquiry.dto.InquiryCreateRequest;
import com.jstudy.inout.inquiry.entity.InquiryTargetType;
import com.jstudy.inout.inquiry.service.InquiryCommentService;
import com.jstudy.inout.inquiry.service.InquiryService;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.leave.service.AnnualLeaveService;
import com.jstudy.inout.order.dto.CartAddRequest;
import com.jstudy.inout.order.entity.OrderDetail;
import com.jstudy.inout.order.entity.OrderDetailStatus;
import com.jstudy.inout.order.entity.OrderRequest;
import com.jstudy.inout.order.entity.OrderStatus;
import com.jstudy.inout.order.repository.OrderDetailRepository;
import com.jstudy.inout.order.repository.OrderRequestRepository;
import com.jstudy.inout.order.service.CartEmpService;
import com.jstudy.inout.payment.entity.ChargeRequest;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.repository.ChargeRequestRepository;
import com.jstudy.inout.payment.repository.DepositAccountRepository;
import com.jstudy.inout.payment.repository.DepositHistoryRepository;
import com.jstudy.inout.request.dto.ChangeRequestDtos.CreateRequest;
import com.jstudy.inout.request.dto.ChangeRequestDtos.ItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.WrongItemQuantity;
import com.jstudy.inout.request.dto.ChangeRequestDtos.StatusRequest;
import com.jstudy.inout.request.entity.ChangeRequestCategory;
import com.jstudy.inout.request.entity.ChangeRequestRefType;
import com.jstudy.inout.request.entity.ChangeRequestStatus;
import com.jstudy.inout.request.entity.DeliveryIssueType;
import com.jstudy.inout.request.service.ActorRole;
import com.jstudy.inout.request.service.ChangeRequestService;
import com.jstudy.inout.stock.dto.count.StockCountLineResponse;
import com.jstudy.inout.stock.dto.count.StockCountSubmitRequest;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.AdjustRequest;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveLine;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.ReceiveRequest;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.SettingsRequest;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.StockResponse;
import com.jstudy.inout.stock.dto.store.StoreStockDtos.UseRequest;
import com.jstudy.inout.stock.entity.Item;
import com.jstudy.inout.stock.entity.ItemCategory;
import com.jstudy.inout.stock.entity.StockReceivingHistory;
import com.jstudy.inout.stock.entity.StockUsageHistory;
import com.jstudy.inout.stock.repository.ItemCategoryRepository;
import com.jstudy.inout.stock.repository.ItemRepository;
import com.jstudy.inout.stock.repository.StockReceivingHistoryRepository;
import com.jstudy.inout.stock.repository.StockUsageHistoryRepository;
import com.jstudy.inout.stock.service.StockCountService;
import com.jstudy.inout.stock.service.StoreReceiptService;
import com.jstudy.inout.stock.service.StoreStockService;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 실제 운영 중인 프랜차이즈처럼 보이는 데모 데이터.
 *
 * 매장 5곳 · 본사 2명 · 점주 5명 · 직원 20명 · 상품 64종을 만들고, 지난 3주 동안의 발주 → 결제 → 본사 승인 → 배송 →
 * 수령 확인 → 매장 재고 사용 → 재고 실사 → 수정 요청·연차·문의 흐름을 쌓는다.
 *
 * - 발주·결제·승인·배송은 메일이 나가지 않도록 엔티티를 직접 만든다 (실제 흐름의 상태 전이 메일이 샘플 주소로 나가지 않게).
 * - 수령 확인·재고 사용·실사·수정 요청·연차·문의는 실제 서비스를 불러 만든다 (재고·이력·알림이 실제와 똑같이 맞는다).
 * - 서비스는 "지금" 시각으로 기록하므로, 마지막에 생성 시각을 지난 날짜로 옮긴다 (backdate).
 *
 * 로그인 계정(admin1·owner1~5·emp1~20)은 예전과 같다. 비밀번호는 {@link DemoPassword}(로컬은 inout1234!, 배포 서버는 DEMO_PASSWORD).
 * 같은 결과가 나오도록 난수 씨앗을 고정한다.
 */
@Slf4j
@Component
@Profile({"local", "demo", "dev"})
@RequiredArgsConstructor
public class DemoDataGenerator {

    private final RoleRepository roleRepository;
    private final StoreRepository storeRepository;
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final DemoPassword demoPassword;
    private final ItemCategoryRepository categoryRepository;
    private final ItemRepository itemRepository;
    private final DemoSupplySetup supplySetup;
    private final StockReceivingHistoryRepository receivingHistoryRepository;
    private final StockUsageHistoryRepository usageHistoryRepository;
    private final DepositAccountRepository depositAccountRepository;
    private final DepositHistoryRepository depositHistoryRepository;
    private final ChargeRequestRepository chargeRequestRepository;
    private final OrderRequestRepository orderRequestRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final DeliveryRepository deliveryRepository;
    private final StoreReceiptService storeReceiptService;
    private final StoreStockService storeStockService;
    private final StockCountService stockCountService;
    private final ChangeRequestService changeRequestService;
    private final AnnualLeaveService annualLeaveService;
    private final InquiryService inquiryService;
    private final InquiryCommentService inquiryCommentService;
    private final CartEmpService cartEmpService;
    private final DemoProductImages images;
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    private Random random;
    private final List<Backdate> backdates = new ArrayList<>();
    /** 맨 마지막에 실행할 시각 보정 SQL (중간에 실행하면 뒤이은 엔티티 갱신이 덮어쓸 수 있다) */
    private final List<Object[]> deferredUpdates = new ArrayList<>();
    /** 상품별 첫 협력사 입고 이력 id (여유분을 실제 쓰인 만큼으로 줄일 때 쓴다) */
    private final Map<Long, Long> firstReceiptIdByItem = new HashMap<>();
    /** 발주 승인 출고 이력. 매장별로 만들어 날짜 순서가 뒤섞이므로, 다 만든 뒤 날짜 순으로 '처리 후' 재고를 다시 매긴다 */
    private final List<HqUsage> hqUsages = new ArrayList<>();
    /** 발주 승인으로 빠질 만큼 첫 입고에 미리 더해 두는 수량 */
    private static final int HQ_RESERVE = 400;
    /** 실사표 번호를 그날 날짜로 바꾼 내역 (예전 번호 → 새 번호). 알림 문구도 같은 번호로 맞출 때 쓴다 */
    private final Map<String, String> renamedSheetCodes = new LinkedHashMap<>();

    public Map<String, String> renamedSheetCodes() {
        return Map.copyOf(renamedSheetCodes);
    }
    /** 데모 데이터의 "지금". 매일 새로 만들므로 만들 때마다 정한다 (필드에서 한 번만 정하면 서버를 켠 날짜에 머문다) */
    private LocalDateTime now;

    /** 생성 시각을 옮길 행 */
    private record HqUsage(Long itemId, Long historyId, int quantity, LocalDateTime at) {
    }

    private record Backdate(String table, String idColumn, String timeColumn, Long id, LocalDateTime at) {
    }

    /** 매장 한 곳의 사람들 */
    private record Branch(Store store, User owner, List<User> employees, DepositAccount account) {
        User emp(int i) {
            return employees.get(i % employees.size());
        }
    }

    // ── 사람·매장 ─────────────────────────────────────────────

    private static final String[][] BRANCHES = {
            // 이름, 주소, 전화
            {"인아웃 합정점", "서울 마포구 양화로 45, 1층", "02-332-1045"},
            {"인아웃 연남점", "서울 마포구 동교로 238, 1층", "02-325-2238"},
            {"인아웃 성수점", "서울 성동구 연무장길 41, 1층", "02-462-0041"},
            {"인아웃 판교점", "경기 성남시 분당구 판교역로 152, 1층", "031-707-0152"},
            {"인아웃 해운대점", "부산 해운대구 구남로 24, 1층", "051-741-0024"},
    };
    private static final String[] OWNERS = {"박지훈", "최유진", "정하늘", "강도윤", "윤서아"};
    /** emp1 ~ emp20 이름. emp(i)는 BRANCHES[i % 5]에 소속된다 (예전 배치와 같다) */
    private static final String[] EMPLOYEES = {
            "한소희", "오민석", "서지민", "배준호", "임채원",
            "신우진", "조아라", "황민재", "송다은", "안태윤",
            "문서영", "장현우", "권나연", "류지성", "홍예린",
            "남궁민", "고은비", "백승호", "유하린", "전도현",
    };

    // ── 상품 ─────────────────────────────────────────────────

    /** 매장에서 자주 쓰는 상품 (발주·사용이 많다) */
    private static final List<String> STAPLES = List.of(
            "house-blend", "milk", "vanilla", "cane", "ice-cup", "hot-cup", "ice-lid", "straw", "croissant", "choco-powder");

    // ── 전체 순서 ─────────────────────────────────────────────

    public void generate() {
        generate(LocalDateTime.now());
    }

    void generate(LocalDateTime at) {
        now = at;
        random = new Random(20261124L);
        backdates.clear();
        deferredUpdates.clear();
        firstReceiptIdByItem.clear();
        hqUsages.clear();
        depositRequestIdByBranch.clear();
        renamedSheetCodes.clear();
        lastHistoryIdByStore.clear();

        String pw = passwordEncoder.encode(demoPassword.value());
        Role adminRole = roleRepository.save(Role.builder().roleName("ROLE_ADMIN").build());
        Role ownerRole = roleRepository.save(Role.builder().roleName("ROLE_OWNER").build());
        Role empRole = roleRepository.save(Role.builder().roleName("ROLE_EMPLOYEE").build());

        Store headquarters = storeRepository.save(Store.builder().name("인아웃 본사").address("서울 강남구 테헤란로 152, 12층").phone("02-555-0152").build());
        User admin = user("admin1@test.com", "김민준", headquarters, pw, adminRole, LocalDate.of(1986, 3, 14));
        user("admin2@test.com", "이서연", headquarters, pw, adminRole, LocalDate.of(1991, 9, 2));

        List<Branch> branches = createBranches(pw, ownerRole, empRole, admin);
        Map<String, Item> items = createItems(admin);

        for (int b = 0; b < branches.size(); b++) {
            createOrders(branches.get(b), b, items, admin);
        }
        settleHqStock(items);
        em.flush();
        for (int b = 0; b < branches.size(); b++) {
            storeStockHistory(branches.get(b), b);
        }
        for (int b = 0; b < branches.size(); b++) {
            changeRequests(branches.get(b), b, admin);
            leaves(branches.get(b), b);
            charges(branches.get(b), b, admin);
        }
        inquiries(branches, admin);
        carts(branches, items);

        em.flush();
        applyBackdates();
        settleDepositBalances();
        em.clear();
        log.info("[데모 데이터] 매장 {}곳 · 상품 {}종 · 발주 {}건을 만들었습니다.",
                branches.size(), items.size(), orderRequestRepository.count());
    }

    // ── 매장·사람 ─────────────────────────────────────────────

    private List<Branch> createBranches(String pw, Role ownerRole, Role empRole, User admin) {
        List<Branch> branches = new ArrayList<>();
        for (int i = 0; i < BRANCHES.length; i++) {
            Store store = storeRepository.save(Store.builder()
                    .name(BRANCHES[i][0]).address(BRANCHES[i][1]).phone(BRANCHES[i][2]).build());
            User owner = user("owner" + (i + 1) + "@test.com", OWNERS[i], store, pw, ownerRole,
                    LocalDate.of(1978 + i * 3, 1 + i * 2, 10 + i));

            DepositAccount account = depositAccountRepository.save(
                    DepositAccount.builder().user(owner).store(store).balance(0L).build());
            deposit(account, TransactionType.CHARGE, 20_000_000L, "가맹 계약 초기 예치금", DepositSource.manual(), null, admin, daysAgo(30, 10));
            branches.add(new Branch(store, owner, new ArrayList<>(), account));
        }
        for (int i = 1; i <= EMPLOYEES.length; i++) {
            Branch branch = branches.get(i % branches.size());
            User emp = user("emp" + i + "@test.com", EMPLOYEES[i - 1], branch.store(), pw, empRole,
                    LocalDate.of(1993 + (i % 9), 1 + (i % 12), 1 + (i * 3) % 27));
            emp.changeBasicInfo(emp.getName(), emp.getPhone(), emp.getProfileImageUrl(), LocalDate.now().minusDays(40 + i * 53L));
            if (i == 20) {
                emp.updateStatusAndStore(UserStatus.ON_LEAVE, branch.store());   // 휴직 시연
            }
            if (i == 19) {
                for (int f = 0; f < 5; f++) {
                    emp.increaseFailedAttempt();                                 // 로그인 5회 실패 잠금 시연
                }
            }
            if (i != 20) {
                branch.employees().add(emp);
            }
        }
        return branches;
    }

    private User user(String email, String name, Store store, String pw, Role role, LocalDate birthday) {
        User user = userRepository.save(User.builder()
                .email(email).password(pw).name(name)
                .phone(String.format("010-%04d-%04d", 2000 + random.nextInt(7000), 1000 + random.nextInt(9000)))
                .birthday(birthday).store(store).status(UserStatus.ACTIVE)
                .deleted(false).isLocked(false).loginFailCount(0)
                .build());
        // 한 트랜잭션에서 이 User를 계속 쓰므로 메모리의 역할 목록도 채운다 (역할을 확인하는 서비스가 빈 목록을 보지 않게)
        user.getUserRoles().add(userRoleRepository.save(UserRole.builder().user(user).role(role).build()));
        return user;
    }

    // ── 상품 ─────────────────────────────────────────────────

    private Map<String, Item> createItems(User admin) {
        DemoSupplySetup.Suppliers suppliers = supplySetup.ensureSuppliers();
        Map<String, ItemCategory> categories = new LinkedHashMap<>();
        Map<String, Item> items = new LinkedHashMap<>();
        for (DemoCatalog.Product pr : DemoCatalog.PRODUCTS) {
            ItemCategory category = categories.computeIfAbsent(pr.category(),
                    c -> categoryRepository.save(ItemCategory.builder().categoryName(c).build()));
            // 발주 승인으로 빠질 만큼을 먼저 넣어 두고, 승인 때 빼서 목표 재고(hqStock)에 맞춘다
            int reserve = HQ_RESERVE;
            Item item = Item.builder()
                    .name(pr.name()).category(category).unitPrice(pr.price())
                    .minStockLevel(pr.hqMin()).currentStock(pr.hqStock() + reserve)
                    .unitDescription(pr.unit()).description(pr.description())
                    .imageUrl(images.write(pr.key(), pr.shape(), pr.label(), pr.color()))
                    .deleted(false).build();
            suppliers.assignTo(item, pr.category());
            itemRepository.save(item);
            supplySetup.ensureCosts(item, pr);
            StockReceivingHistory first = receivingHistoryRepository.save(StockReceivingHistory.builder()
                    .item(item).user(admin).receivingQuantity(pr.hqStock() + reserve)
                    .resultStock(pr.hqStock() + reserve).unitCost(item.stockUnitCost()).memo("협력사 정기 입고").build());
            backdateStock("stock_receiving_history", first.getHistoryId(), daysAgo(28, 9));
            firstReceiptIdByItem.put(item.getItemId(), first.getHistoryId());
            items.put(pr.key(), item);
        }
        return items;
    }

    // ── 발주 ─────────────────────────────────────────────────

    /**
     * 매장당 15건: 반려·취소 2건(2~3주 전), 수령까지 끝난 7건(5~12일 전), 수령 대기 3건, 출고 대기 1건, 오늘 결제·기안 2건.
     * 수령 확인은 배송 완료 14일 안에만 받으므로 수령까지 끝난 발주는 12일 전보다 오래되지 않게 둔다.
     */
    private void createOrders(Branch branch, int b, Map<String, Item> items, User admin) {
        record Plan(int daysAgo, OrderStatus status, DeliveryStatus delivery) {
        }
        List<Plan> plans = List.of(
                new Plan(20, OrderStatus.REJECTED, null),
                new Plan(16, OrderStatus.CANCELLED, null),
                new Plan(12, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(11, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(10, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(8, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(7, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(6, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(5, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(3, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(2, OrderStatus.APPROVED, DeliveryStatus.COMPLETED),
                new Plan(2, OrderStatus.APPROVED, DeliveryStatus.SHIPPING),
                new Plan(1, OrderStatus.APPROVED, DeliveryStatus.READY),
                new Plan(0, OrderStatus.ORDERED, null),
                new Plan(0, OrderStatus.REQUESTED, null));

        int n = 0;
        for (Plan plan : plans) {
            User requester = branch.emp(n++);
            // 오늘 발주는 시각을 더해도 지금보다 미래가 되지 않게 (기안 ≤ 3시간 전, 결제 ≤ 2시간 전, 승인 ≤ 1시간 전)
            // 밤 12시에 만들면 3시간 전은 어제라, 오늘 발주는 오늘 0시보다 앞서지 않게 한다 (대시보드의 "오늘 들어온 발주")
            LocalDateTime dayStart = now.toLocalDate().minusDays(plan.daysAgo()).atStartOfDay();
            LocalDateTime requested = notBefore(notAfter(daysAgo(plan.daysAgo(), 9 + random.nextInt(8)), now.minusHours(3)), dayStart);
            Map<Item, Integer> lines = pickLines(items, plan.daysAgo() >= 10 ? 4 : 3);
            long total = lines.entrySet().stream().mapToLong(e -> e.getKey().getUnitPrice() * e.getValue()).sum();

            boolean paid = plan.status() != OrderStatus.REQUESTED && plan.status() != OrderStatus.CANCELLED;
            LocalDateTime paidAt = notBefore(notAfter(requested.plusHours(1 + random.nextInt(3)), now.minusHours(2)), requested);
            LocalDateTime decidedAt = notBefore(notAfter(paidAt.plusHours(2 + random.nextInt(4)), now.minusHours(1)), paidAt);

            OrderRequest order = orderRequestRepository.save(OrderRequest.builder()
                    .requestUser(requester)
                    .processUser(paid ? branch.owner() : null)
                    .status(plan.status())
                    .totalPrice(total)
                    .requestDate(requested)
                    .processDate(plan.status() == OrderStatus.REQUESTED ? null
                            : plan.status() == OrderStatus.CANCELLED ? requested.plusHours(2) : decidedAt)
                    .rejectReason(plan.status() == OrderStatus.REJECTED ? "협력사 결품으로 이번 주 출고가 어렵습니다. 다음 주에 다시 발주해 주세요." : null)
                    .memo(plan.status() == OrderStatus.CANCELLED ? "직원 기안 취소 (중복 발주)" : null)
                    .receiverName(branch.owner().getName())
                    .receiverPhone(branch.store().getPhone())
                    .destinationAddress(branch.store().getAddress())
                    .build());

            OrderDetailStatus detailStatus = switch (plan.status()) {
                case APPROVED -> OrderDetailStatus.APPROVED;
                case REJECTED, CANCELLED -> OrderDetailStatus.REJECTED;
                default -> OrderDetailStatus.WAITING;
            };
            for (Map.Entry<Item, Integer> line : lines.entrySet()) {
                OrderDetail detail = orderDetailRepository.save(OrderDetail.builder()
                        .orderRequest(order).item(line.getKey()).requestQuantity(line.getValue())
                        .itemPriceSnapshot(line.getKey().getUnitPrice()).status(detailStatus)
                        .unitCost(detailStatus == OrderDetailStatus.APPROVED ? line.getKey().stockUnitCost() : null)
                        .shippedAt(detailStatus == OrderDetailStatus.APPROVED ? decidedAt : null).build());
                // 같은 트랜잭션에서 수령 확인 서비스가 order.getOrderDetails()로 품목을 읽으므로 목록에도 넣는다
                order.getOrderDetails().add(detail);
            }

            if (paid) {
                deposit(branch.account(), TransactionType.PAYMENT, total, "발주 결제 (#" + order.getId() + ")",
                        DepositSource.orderPayment(order.getId()), order.getRequestUser(), branch.owner(), paidAt);
            }
            if (plan.status() == OrderStatus.REJECTED) {
                deposit(branch.account(), TransactionType.REFUND, total, "본사 반려 환불 (#" + order.getId() + ")",
                        DepositSource.orderReject(order.getId()), null, admin, decidedAt);
            }
            if (plan.status() == OrderStatus.APPROVED) {
                for (Map.Entry<Item, Integer> line : lines.entrySet()) {
                    Item item = line.getKey();
                    item.removeStock(line.getValue());
                    StockUsageHistory used = usageHistoryRepository.save(StockUsageHistory.builder()
                            .item(item).user(admin).usageQuantity(line.getValue()).resultStock(item.getCurrentStock())
                            .memo("발주 승인 출고 (#" + order.getId() + ")").build());
                    backdateStock("stock_usage_history", used.getHistoryId(), decidedAt);
                    hqUsages.add(new HqUsage(item.getItemId(), used.getHistoryId(), line.getValue(), decidedAt));
                }
                delivery(order, plan.delivery(), decidedAt, plan.daysAgo());
            }
        }
    }

    /**
     * 본사 재고를 계획한 수량(DemoCatalog의 hqStock)에 맞춘다.
     * 승인 출고에 쓰이지 않고 남은 여유분은 "처음부터 들어오지 않은 것"으로 돌린다:
     * 첫 입고 수량과 이후 이력의 결과 재고에서 그만큼 뺀다.
     * (예전에는 남은 여유분을 어제 날짜 '사용'으로 남겨, 본사 발주 초안이 품목마다 수백 개가
     *  최근 7일에 나갔다고 읽고 2억 원대 초안을 만들었다 — TROUBLESHOOTING 5.6)
     * 승인 출고 이력은 매장 순서로 만들어져 날짜와 만든 순서가 다르다. 그래서 '처리 후' 재고는
     * 만들 때의 값을 쓰지 않고, 첫 입고에서 날짜 순으로 빼 가며 다시 매긴다 (TROUBLESHOOTING 5.23)
     */
    private void settleHqStock(Map<String, Item> items) {
        for (DemoCatalog.Product pr : DemoCatalog.PRODUCTS) {
            Item item = items.get(pr.key());
            int excess = item.getCurrentStock() - pr.hqStock();
            restackUsageResults(item.getItemId(), pr.hqStock() + HQ_RESERVE - excess);
            if (excess == 0) {
                continue;
            }
            if (excess > 0) {
                item.removeStock(excess);
            } else {
                item.addStock(-excess);
            }
            defer("UPDATE `stock_receiving_history` SET `receiving_quantity` = `receiving_quantity` - ?, "
                    + "`result_stock` = `result_stock` - ? WHERE `history_id` = ?",
                    excess, excess, firstReceiptIdByItem.get(item.getItemId()));
        }
    }

    /** 첫 입고 뒤 재고(firstStock)에서 승인 출고를 날짜 순으로 빼 가며 각 이력의 '처리 후' 재고를 정한다 */
    private void restackUsageResults(Long itemId, int firstStock) {
        int stock = firstStock;
        List<HqUsage> usages = hqUsages.stream().filter(u -> u.itemId().equals(itemId))
                .sorted(java.util.Comparator.comparing(HqUsage::at).thenComparing(HqUsage::historyId)).toList();
        for (HqUsage u : usages) {
            stock -= u.quantity();
            defer("UPDATE `stock_usage_history` SET `result_stock` = ? WHERE `history_id` = ?", stock, u.historyId());
        }
    }

    /** 자주 쓰는 상품 위주로 2~maxLines 품목 */
    private Map<Item, Integer> pickLines(Map<String, Item> items, int maxLines) {
        Map<Item, Integer> lines = new LinkedHashMap<>();
        List<String> keys = new ArrayList<>(items.keySet());
        int count = 2 + random.nextInt(maxLines - 1);
        while (lines.size() < count) {
            String key = random.nextInt(10) < 7 ? STAPLES.get(random.nextInt(STAPLES.size())) : keys.get(random.nextInt(keys.size()));
            Item item = items.get(key);
            lines.putIfAbsent(item, item.getUnitPrice() > 30_000 ? 2 + random.nextInt(3) : 4 + random.nextInt(7));   // 박스 상품 2~4, 나머지 4~10
        }
        return lines;
    }

    private void delivery(OrderRequest order, DeliveryStatus status, LocalDateTime approvedAt, int daysAgo) {
        boolean waybill = status != DeliveryStatus.READY;
        LocalDateTime shipped = approvedAt.plusHours(18);
        if (shipped.isAfter(now)) {
            shipped = now.minusHours(3);
        }
        LocalDateTime delivered = shipped.plusHours(20);
        if (delivered.isAfter(now)) {
            delivered = now.minusHours(1);
        }
        deliveryRepository.save(Delivery.builder()
                .orderRequest(order).status(status)
                .receiverName(order.getReceiverName()).receiverPhone(order.getReceiverPhone())
                .destinationAddress(order.getDestinationAddress())
                .carrier(waybill ? DeliveryService.CARRIER_CJ : null)
                .trackingNumber(waybill ? trackingNumber() : null)
                .shippedAt(waybill ? shipped : null)
                .deliveredAt(status == DeliveryStatus.COMPLETED ? delivered : null)
                .expectedDate(waybill ? shipped.toLocalDate().plusDays(1 + random.nextInt(2)) : null)
                .build());
    }

    private String trackingNumber() {
        StringBuilder sb = new StringBuilder("56");
        for (int i = 0; i < 10; i++) {
            sb.append(random.nextInt(10));
        }
        return sb.toString();
    }

    // ── 수령 확인·매장 재고 사용 ──────────────────────────────

    /** 매장 재고를 바꾸는 일 하나와 그 시각 */
    private record StockStep(LocalDateTime at, Runnable run) {
    }

    /**
     * 매장 재고의 수령·사용·조정·실사를 날짜 순서대로 만든다.
     * 종류별로 만들고 날짜만 옮기면 '처리 후' 수량과 이력의 순서가 날짜와 어긋난다.
     * 완료된 배송은 4일 이전 것까지 수령 확인한다 (최근 2건과 배송 중 1건은 수령 대기로 남긴다).
     */
    private void storeStockHistory(Branch branch, int b) {
        List<StockStep> steps = new ArrayList<>();
        addReceipts(steps, branch);
        // 매장 사용: 어제까지 하루 네 번, 오늘은 두 품목 (실사표 대상인 '최근 사용'이 늘 생기게 한다)
        for (int day = 8; day >= 1; day--) {
            for (int i = 0; i < 4; i++) {
                User emp = branch.emp(day + i);
                steps.add(new StockStep(daysAgo(day, 11 + random.nextInt(8)), () -> useOne(branch, emp)));
            }
        }
        steps.add(new StockStep(now.minusHours(2), () -> useForToday(branch)));
        steps.add(new StockStep(daysAgo(3, 18), () -> discardOne(branch)));
        addStockCounts(steps, branch, b);

        steps.stream().sorted(java.util.Comparator.comparing(StockStep::at)).forEach(step -> {
            step.run().run();
            backdateNewHistories(branch, step.at());
        });
    }

    private void addReceipts(List<StockStep> steps, Branch branch) {
        List<OrderRequest> orders = orderRequestRepository.findAll().stream()
                .filter(o -> o.getRequestUser().getStore() != null
                        && o.getRequestUser().getStore().getId().equals(branch.store().getId()))
                .filter(o -> o.getStatus() == OrderStatus.APPROVED)
                .sorted((a, c) -> a.getRequestDate().compareTo(c.getRequestDate()))
                .toList();
        int k = 0;
        for (OrderRequest order : orders) {
            Delivery delivery = deliveryRepository.findByOrderRequest_Id(order.getId()).orElseThrow();
            if (delivery.getStatus() != DeliveryStatus.COMPLETED || delivery.getDeliveredAt().isAfter(now.minusDays(4))) {
                continue;
            }
            List<OrderDetail> details = orderDetailRepository.findAll().stream()
                    .filter(d -> d.getOrderRequest().getId().equals(order.getId())).toList();
            List<ReceiveLine> lines = new ArrayList<>();
            for (int i = 0; i < details.size(); i++) {
                OrderDetail d = details.get(i);
                // 가끔 한 품목을 덜 받는다 (배송 이상 신고 데이터가 된다)
                int qty = (k % 4 == 1 && i == 0 && d.getRequestQuantity() > 1) ? d.getRequestQuantity() - 1 : d.getRequestQuantity();
                lines.add(new ReceiveLine(d.getOrderDetailId(), qty));
            }
            User receiver = branch.emp(k++);
            LocalDateTime receivedAt = delivery.getDeliveredAt().plusMinutes(40);
            steps.add(new StockStep(receivedAt, () -> {
                storeReceiptService.receive(receiver.getId(), order.getId(), new ReceiveRequest(lines));
                defer("UPDATE `delivery` SET `received_at` = ? WHERE `delivery_id` = ?", receivedAt, delivery.getId());
                settingsForNewStocks(branch);
            }));
        }
    }

    /** 처음 받은 상품의 보관 위치·안전재고를 점주가 정한다 */
    private void settingsForNewStocks(Branch branch) {
        for (StockResponse s : storeStockService.getStoreStocks(branch.owner().getId())) {
            if (s.getMinStockLevel() > 0) {
                continue;
            }
            DemoCatalog.Product pr = product(s.getItemName());
            // 비싼 박스 상품(컵·생지 등)은 한 번에 2~4박스만 받으므로 안전재고 1, 자주 쓰는 낱개 상품은 4
            int min = pr == null ? 2 : pr.price() > 30_000 ? 1 : (STAPLES.contains(pr.key()) ? 4 : 2);
            storeStockService.updateSettings(branch.owner().getId(), s.getStoreStockId(),
                    new SettingsRequest(min, pr == null ? null : pr.location()));
        }
    }

    /** 한 번에 1~2개를 쓰되 안전재고까지 내려가지는 않게 한다 → 대부분은 넉넉하고 몇 품목만 부족하게 보인다 */
    private void useOne(Branch branch, User emp) {
        List<StockResponse> usable = storeStockService.getStoreStocks(branch.owner().getId()).stream()
                .filter(s -> s.getQuantity() > s.getMinStockLevel() + 2).toList();
        if (usable.isEmpty()) {
            return;
        }
        StockResponse s = usable.get(random.nextInt(usable.size()));
        storeStockService.use(emp.getId(), new UseRequest(s.getItemId(), 1 + random.nextInt(2), "영업 중 사용"));
    }

    private void useForToday(Branch branch) {
        storeStockService.getStoreStocks(branch.owner().getId()).stream()
                .filter(s -> s.getQuantity() > 1).limit(2)
                .forEach(s -> storeStockService.use(branch.emp(s.getStoreStockId().intValue()).getId(),
                        new UseRequest(s.getItemId(), 1, "오픈 준비")));
    }

    /** 점주 조정 1건 (파손 폐기) */
    private void discardOne(Branch branch) {
        storeStockService.getStoreStocks(branch.owner().getId()).stream()
                .filter(s -> s.getQuantity() >= 3).findFirst()
                .ifPresent(s -> storeStockService.adjust(branch.owner().getId(),
                        new AdjustRequest(s.getItemId(), s.getQuantity() - 1, "운반 중 파손 1개 폐기")));
    }

    // ── 재고 실사 ─────────────────────────────────────────────

    /**
     * 1주 전 실사(승인 완료), 3일 전 실사(매장 2곳은 반려), 어제 제출된 실사(승인 대기), 오늘 아침 실사표(작성 중).
     */
    private void addStockCounts(List<StockStep> steps, Branch branch, int b) {
        addCount(steps, branch, daysAgo(7, 9), 1, daysAgo(7, 21), daysAgo(7, 22),
                id -> stockCountService.approve(id, branch.owner().getId()));
        addCount(steps, branch, daysAgo(3, 9), 2, daysAgo(3, 21), daysAgo(3, 22), id -> {
            if (b % 2 == 1) {
                stockCountService.reject(id, branch.owner().getId(), "원두 수량이 어제 수령분과 맞지 않습니다. 창고 안쪽까지 다시 세어 주세요.");
            } else {
                stockCountService.approve(id, branch.owner().getId());
            }
        });
        addCount(steps, branch, daysAgo(1, 9), 3, daysAgo(1, 21), null, null);   // 점주 승인 대기
        LocalDateTime today = now.minusHours(Math.min(3, now.getHour()));
        steps.add(new StockStep(today, () -> countSheet(branch, today)));   // 오늘 아침 실사표 (작성 중)
    }

    /** 실사표 만들기 → 직원 제출 → 점주 처리. 점주 처리가 없으면 승인 대기로 남는다 */
    private void addCount(List<StockStep> steps, Branch branch, LocalDateTime createdAt, int seed, LocalDateTime submittedAt,
                          LocalDateTime decidedAt, java.util.function.Consumer<Long> decide) {
        Long[] sheetId = new Long[1];
        steps.add(new StockStep(createdAt, () -> sheetId[0] = countSheet(branch, createdAt)));
        steps.add(new StockStep(submittedAt, () -> submitCount(branch, sheetId[0], seed, submittedAt)));
        if (decide != null) {
            steps.add(new StockStep(decidedAt, () -> decide.accept(sheetId[0])));
        }
    }

    /**
     * 실사표를 만든다. 그 전에 사용 기록을 남겨 두어 대상이 비지 않는다.
     * (같은 트랜잭션 안에서 서비스 예외를 잡으면 전체가 롤백되므로, 실패하지 않게 조건을 맞춘다)
     */
    private Long countSheet(Branch branch, LocalDateTime at) {
        Long id = stockCountService.createSheetForStore(branch.store().getId(), null, false);
        backdate("stock_count_sheet", "sheet_id", id, at);
        // 번호도 그날 날짜로 맞춘다 (실사표 번호 = SC{매장}-{yyMMdd-HHmm}, 서비스는 지금 시각으로 만든다)
        em.flush();
        String oldCode = jdbc.queryForObject("SELECT `sheet_code` FROM `stock_count_sheet` WHERE `sheet_id` = ?", String.class, id);
        String newCode = "SC" + branch.store().getId() + "-" + at.format(java.time.format.DateTimeFormatter.ofPattern("yyMMdd-HHmm"));
        renamedSheetCodes.put(oldCode, newCode);
        defer("UPDATE `stock_count_sheet` SET `sheet_code` = ? WHERE `sheet_id` = ?", newCode, id);
        return id;
    }

    /** 대부분 기록과 같고, 몇 품목은 1~2개 다르게 센다 */
    private void submitCount(Branch branch, Long sheetId, int seed, LocalDateTime at) {
        User emp = branch.emp(seed);
        List<StockCountLineResponse> lines = stockCountService.getSheet(emp.getId(), sheetId).getLines();
        List<StockCountSubmitRequest.Line> counted = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            StockCountLineResponse l = lines.get(i);
            int diff = (i + seed) % 4 == 0 ? -1 : (i + seed) % 7 == 0 ? 1 : 0;
            counted.add(new StockCountSubmitRequest.Line(l.getLineId(), Math.max(0, l.getSystemQty() + diff)));
        }
        stockCountService.submit(sheetId, emp.getId(), new StockCountSubmitRequest(counted));
        defer("UPDATE `stock_count_sheet` SET `submitted_at` = ? WHERE `sheet_id` = ?", at, sheetId);
    }

    // ── 수정 요청 ─────────────────────────────────────────────

    private void changeRequests(Branch branch, int b, User admin) {
        List<OrderRequest> orders = orderRequestRepository.findAll().stream()
                .filter(o -> o.getRequestUser().getStore() != null
                        && o.getRequestUser().getStore().getId().equals(branch.store().getId())
                        && o.getStatus() == OrderStatus.APPROVED)
                .sorted((a, c) -> c.getRequestDate().compareTo(a.getRequestDate()))
                .toList();
        // 수량으로 처리하는 신고(파손·오배송)는 수령 확인을 마친 발주에만 남길 수 있다
        OrderRequest recent = orders.stream()
                .filter(o -> deliveryRepository.findByOrderRequest_Id(o.getId()).filter(Delivery::isReceived).isPresent())
                .findFirst().orElse(orders.get(Math.min(3, orders.size() - 1)));

        // 배송 이상 (직원 → 본사): 처리 중
        // 신고 내용은 실제 수령 기록에서 만든다: 이 매장에서 덜 받은 품목이 있는 발주를 골라 그 품목·수량으로 적는다
        // (예전에는 아무 발주에 "멸균우유 1박스 덜 왔습니다"를 붙여, 수령 기록과 신고 내용이 어긋났다)
        orderDetailRepository.findAll().stream()
                .filter(d -> orders.stream().anyMatch(o -> o.getId().equals(d.getOrderRequest().getId())))
                .filter(d -> d.getReceivedQuantity() != null && d.getReceivedQuantity() < d.getRequestQuantity())
                .max((x, y) -> x.getOrderRequest().getId().compareTo(y.getOrderRequest().getId()))
                .ifPresent(d -> {
                    int missing = d.getRequestQuantity() - d.getReceivedQuantity();
                    String unit = d.getItem().getUnitDescription() != null ? d.getItem().getUnitDescription() : "개";
                    Long shortage = request(branch.emp(b), ActorRole.EMPLOYEE, ChangeRequestCategory.DELIVERY_ISSUE,
                            DeliveryIssueType.SHORTAGE, null, ChangeRequestRefType.ORDER, d.getOrderRequest().getId(),
                            d.getItem().getName() + " " + missing + unit + " 덜 왔습니다",
                            "발주 " + d.getRequestQuantity() + unit + " 중 " + d.getReceivedQuantity() + unit
                                    + "만 도착했습니다. 수령 확인은 받은 수량으로 했습니다.",
                            List.of(new ItemQuantity(d.getOrderDetailId(), missing)), List.of(), daysAgo(9, 15));
                    status(admin, ActorRole.ADMIN, shortage, ChangeRequestStatus.IN_PROGRESS,
                            "창고 재고를 확인하고 있습니다.");
                });

        // 배송 이상 (점주 → 본사): 접수 (매장마다 종류를 바꾼다)
        DeliveryIssueType[] types = {DeliveryIssueType.DAMAGED, DeliveryIssueType.WRONG_ITEM, DeliveryIssueType.DAMAGED,
                DeliveryIssueType.OTHER, DeliveryIssueType.WRONG_ITEM};
        String[][] texts = {
                {"아이스컵 박스 파손", "박스 모서리가 찢어져 컵 30개 정도가 오염됐습니다. 사진 확인 부탁드립니다."},
                {"주문과 다른 상품이 왔습니다", ""},
                {"크루아상 생지 해동 상태로 도착", "냉동 박스가 녹아 있었습니다. 반품 가능할까요?"},
                {"배송이 예정보다 하루 늦었습니다", "오전 도착 예정이었는데 다음날 도착했습니다. 다음 주 일정 확인 부탁드립니다."},
                {"주문과 다른 상품이 왔습니다", ""}};
        // 파손·오배송은 실제로 그 발주에 있는 품목으로 적는다
        List<ItemQuantity> broken = List.of();
        List<WrongItemQuantity> wrong = List.of();
        if (types[b] == DeliveryIssueType.WRONG_ITEM) {
            List<OrderDetail> lines = orderDetailRepository.findApprovedWithItemByOrderIds(List.of(recent.getId()));
            OrderDetail d = lines.get(0);
            Item came = itemRepository.findAllByDeletedFalse().stream()
                    .filter(i -> i.getCurrentStock() > 0 && lines.stream().noneMatch(l -> l.getItem().getItemId().equals(i.getItemId())))
                    .min(Comparator.comparing((Item i) -> !i.getCategory().getCategoryId().equals(d.getItem().getCategory().getCategoryId())).thenComparing(Item::getItemId))
                    .orElseThrow();
            broken = List.of(new ItemQuantity(d.getOrderDetailId(), 1));
            wrong = List.of(new WrongItemQuantity(came.getItemId(), 1));
            texts[b] = new String[]{"주문과 다른 상품이 왔습니다",
                    d.getItem().getName() + " 1개 자리에 " + came.getName() + "이(가) 1개 들어 있었습니다. 뜯지 않고 따로 보관 중입니다."};
        }
        if (types[b] == DeliveryIssueType.DAMAGED) {
            OrderDetail d = orderDetailRepository.findApprovedWithItemByOrderIds(List.of(recent.getId())).get(0);
            broken = List.of(new ItemQuantity(d.getOrderDetailId(), 1));
            texts[b] = new String[]{d.getItem().getName() + " 파손", "상자를 열어 보니 1개가 깨져 있었습니다. 쓸 수 없어 따로 빼 두었습니다."};
        }
        request(branch.owner(), ActorRole.OWNER, ChangeRequestCategory.DELIVERY_ISSUE, types[b], null,
                ChangeRequestRefType.ORDER, recent.getId(), texts[b][0], texts[b][1], broken, wrong, daysAgo(1, 10));

        // 상품 정보 오류 (직원 → 본사): 완료
        Long info = request(branch.emp(b + 1), ActorRole.EMPLOYEE, ChangeRequestCategory.ITEM_INFO, null, null,
                ChangeRequestRefType.NONE, null, "오트 음료 단위 표기 확인 부탁드립니다",
                "상품 설명에는 6팩이라고 되어 있는데 실제로는 12팩이 옵니다.", daysAgo(12, 14));
        status(admin, ActorRole.ADMIN, info, ChangeRequestStatus.DONE, "협력사 포장 변경 확인했습니다. 상품 정보를 수정했습니다.");

        // 매장 재고 정정 (직원 → 점주): 접수
        storeStockService.getStoreStocks(branch.owner().getId()).stream().findFirst().ifPresent(s ->
                request(branch.emp(b + 2), ActorRole.EMPLOYEE, ChangeRequestCategory.STOCK_CORRECTION, null, null,
                        ChangeRequestRefType.STORE_STOCK, s.getStoreStockId(), s.getItemName() + " 수량 정정 요청",
                        "기록보다 1개 적습니다. 마감 때 사용 기록을 빠뜨린 것 같습니다.", now.minusHours(5)));

        // 발주 수정 (직원 → 점주): 완료
        Long change = request(branch.emp(b + 3), ActorRole.EMPLOYEE, ChangeRequestCategory.ORDER_CHANGE, null, null,
                ChangeRequestRefType.NONE, null, "내일 발주에 종이 빨대 추가 부탁드립니다",
                "주말 행사로 빨대 소모가 많을 것 같습니다.", daysAgo(4, 16));
        status(branch.owner(), ActorRole.OWNER, change, ChangeRequestStatus.DONE, "다음 발주에 1박스 추가했습니다.");

        // 예치금 충전 요청 (직원 → 점주): 매장 3곳 접수
        if (b % 2 == 0) {
            depositRequestIdByBranch.put(b, request(branch.emp(b + 1), ActorRole.EMPLOYEE, ChangeRequestCategory.DEPOSIT_CHARGE, null, 1_000_000L,
                    ChangeRequestRefType.NONE, null, "예치금 1,000,000원 충전 요청",
                    "다음 주 원두·우유 발주에 예치금이 부족할 것 같습니다.", now.minusHours(3)));
        }

        // 연차 변경 (직원 → 점주): 반려
        if (b % 2 == 1) {
            Long leave = request(branch.emp(b + 2), ActorRole.EMPLOYEE, ChangeRequestCategory.LEAVE_CHANGE, null, null,
                    ChangeRequestRefType.NONE, null, "다음 주 연차 날짜 변경 요청", "화요일에서 목요일로 바꾸고 싶습니다.", daysAgo(2, 13));
            status(branch.owner(), ActorRole.OWNER, leave, ChangeRequestStatus.REJECTED, "목요일은 이미 두 명이 쉬어서 어렵습니다. 수요일은 가능합니다.");
        }
    }

    private Long request(User user, ActorRole role, ChangeRequestCategory category, DeliveryIssueType issueType, Long amount,
                         ChangeRequestRefType refType, Long refId, String title, String content, LocalDateTime at) {
        return request(user, role, category, issueType, amount, refType, refId, title, content, List.of(), List.of(), at);
    }

    private Long request(User user, ActorRole role, ChangeRequestCategory category, DeliveryIssueType issueType, Long amount,
                         ChangeRequestRefType refType, Long refId, String title, String content, List<ItemQuantity> items,
                         List<WrongItemQuantity> wrongItems, LocalDateTime at) {
        Long id = changeRequestService.create(user.getId(), role, CreateRequest.builder()
                .category(category).issueType(issueType).amount(amount).refType(refType).refId(refId)
                .title(title).content(content).items(items).wrongItems(wrongItems).build(), null);
        backdate("change_request", "request_id", id, at);
        return id;
    }

    private void status(User user, ActorRole role, Long requestId, ChangeRequestStatus status, String message) {
        changeRequestService.changeStatus(user.getId(), role, requestId, new StatusRequest(status, message));
    }

    // ── 연차 ─────────────────────────────────────────────────

    private void leaves(Branch branch, int b) {
        LocalDate today = now.toLocalDate();
        Long past = leave(branch.emp(b), today.minusDays(9), today.minusDays(9), LeaveType.SICK, "감기 몸살", daysAgo(8, 11));   // 지난 날짜는 병가만 신청된다
        process(branch, past, LeaveStatus.APPROVED, null);
        Long half = leave(branch.emp(b + 1), today.plusDays(3), today.plusDays(3), LeaveType.HALF_DAY, "병원 진료 (오전 반차)", daysAgo(2, 15));
        process(branch, half, LeaveStatus.APPROVED, null);
        leave(branch.emp(b + 2), today.plusDays(8), today.plusDays(9), LeaveType.ANNUAL, "가족 행사", now.minusHours(4));   // 승인 대기
        if (b % 2 == 0) {
            Long rejected = leave(branch.emp(b + 3), today.plusDays(5), today.plusDays(6), LeaveType.ANNUAL, "여행", daysAgo(3, 10));
            process(branch, rejected, LeaveStatus.REJECTED, "주말 행사 기간이라 인원이 부족합니다. 다음 주로 조정 부탁드려요.");
        }
    }

    private Long leave(User emp, LocalDate start, LocalDate end, LeaveType type, String reason, LocalDateTime at) {
        Long id = annualLeaveService.submitLeave(emp.getId(), AnnualLeaveDto.CreateRequest.builder()
                .startDate(start).endDate(end).type(type).reason(reason).build());
        backdate("annual_leave", "leave_id", id, at);
        return id;
    }

    private void process(Branch branch, Long leaveId, LeaveStatus status, String reason) {
        annualLeaveService.processLeave(leaveId, branch.owner().getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(status).rejectReason(reason).build());
    }

    // ── 예치금 충전 신청 (점주 → 본사) ─────────────────────────

    /** 매장 번호 → 직원의 예치금 충전 요청 ID (점주가 본사에 신청할 때 연결한다) */
    private final Map<Integer, Long> depositRequestIdByBranch = new HashMap<>();

    /**
     * 매장마다 승인된 충전 1건. 합정점은 직원 요청을 받아 본사에 신청한 대기 건(직원 요청이 '처리 중'이 된다),
     * 성수점은 점주가 직접 신청한 대기 건, 판교점은 반려 건.
     */
    private void charges(Branch branch, int b, User admin) {
        ChargeRequest approved = chargeRequestRepository.save(ChargeRequest.builder()
                .requestUser(branch.owner()).amount(2_000_000L)
                .reason("주말 행사 대비 원두·우유 추가 발주 예정입니다.").build());
        approved.approve(admin, 2_000_000L, null);
        deposit(branch.account(), TransactionType.CHARGE, 2_000_000L, "예치금 충전 승인 (요청 #" + approved.getId() + ")",
                DepositSource.chargeRequest(approved.getId()), branch.owner(), admin, daysAgo(11, 15));
        defer("UPDATE `charge_request` SET `request_date` = ?, `process_date` = ? WHERE `id` = ?",
                daysAgo(11, 10), daysAgo(11, 15), approved.getId());

        if (b == 0) {
            Long employeeRequestId = depositRequestIdByBranch.get(b);
            changeRequestService.markDepositChargeRequested(branch.owner().getId(), employeeRequestId, 1_000_000L);
            ChargeRequest pending = chargeRequestRepository.save(ChargeRequest.builder()
                    .requestUser(branch.owner()).amount(1_000_000L)
                    .reason("직원 요청: 다음 주 원두·우유 발주에 예치금이 부족할 것 같습니다.")
                    .changeRequestId(employeeRequestId).build());
            defer("UPDATE `charge_request` SET `request_date` = ? WHERE `id` = ?", now.minusHours(2), pending.getId());
        }
        if (b == 2) {
            ChargeRequest pending = chargeRequestRepository.save(ChargeRequest.builder()
                    .requestUser(branch.owner()).amount(1_500_000L)
                    .reason("신메뉴(고구마 라떼) 출시로 파우더·우유 발주가 늘어납니다.").build());
            defer("UPDATE `charge_request` SET `request_date` = ? WHERE `id` = ?", now.minusHours(4), pending.getId());
        }
        if (b == 3) {
            ChargeRequest rejected = chargeRequestRepository.save(ChargeRequest.builder()
                    .requestUser(branch.owner()).amount(500_000L)
                    .reason("포장재 긴급 발주").build());
            rejected.reject(admin, "입금 확인이 되지 않았습니다. 입금자명을 매장명으로 다시 보내 주세요.");
            defer("UPDATE `charge_request` SET `request_date` = ?, `process_date` = ? WHERE `id` = ?",
                    daysAgo(5, 11), daysAgo(5, 17), rejected.getId());
        }
    }

    // ── 문의 ─────────────────────────────────────────────────

    private void inquiries(List<Branch> branches, User admin) {
        Branch first = branches.get(0);
        Long q1 = inquiry(first.emp(0), InquiryTargetType.OWNER, "유니폼 앞치마 사이즈 교환 가능할까요?",
                "지급받은 앞치마가 조금 커서 S 사이즈로 바꾸고 싶습니다.", daysAgo(6, 12));
        comment(q1, first.owner(), "본사 비품 발주 때 S 사이즈로 같이 신청해 둘게요.");
        inquiry(first.emp(1), InquiryTargetType.OWNER, "마감 정산 시간 문의", "주말 마감 정산은 몇 시까지 하면 될까요?", now.minusHours(6));

        String[][] ownerQs = {
                {"겨울 시즌 메뉴 원재료 공급 일정", "고구마 라떼 파우더는 언제부터 발주할 수 있나요?"},
                {"POS 연동 일정 문의", "매장 POS와 재고 차감 연동은 언제 열리나요?"},
                {"예치금 충전 입금 계좌 확인", "충전 신청 후 입금할 계좌를 다시 알려 주세요."},
                {"냉동 베이커리 보관 기준", "크루아상 생지 냉동 보관 기한이 어떻게 되나요?"},
                {"매장 리뉴얼 기간 발주", "다음 달 리뉴얼 기간에 발주를 잠시 멈출 수 있나요?"}};
        String[] answers = {
                "다음 주 월요일부터 발주 가능합니다. 초도 물량은 매장당 5통으로 제한합니다.",
                "다음 분기 중 순차 오픈 예정입니다. 일정이 정해지면 공지로 안내드리겠습니다.",
                "충전 신청 화면 안내 문구에 계좌를 다시 적어 두었습니다. 입금자명은 매장명으로 부탁드립니다.",
                null,
                "리뉴얼 시작 3일 전에 알려 주시면 정기 배송을 멈춰 드립니다."};
        for (int b = 0; b < branches.size(); b++) {
            Long id = inquiry(branches.get(b).owner(), InquiryTargetType.ADMIN, ownerQs[b][0], ownerQs[b][1],
                    b == 3 ? now.minusHours(1) : daysAgo(2 + b, 14));
            if (answers[b] != null) {
                comment(id, admin, answers[b]);
            }
        }
    }

    private Long inquiry(User user, InquiryTargetType target, String title, String content, LocalDateTime at) {
        InquiryCreateRequest req = new InquiryCreateRequest();
        req.setTitle(title);
        req.setContent(content);
        req.setTargetType(target);
        Long id = inquiryService.createInquiry(user.getId(), req);
        backdate("inquiries", "inquiry_id", id, at);
        return id;
    }

    private void comment(Long inquiryId, User user, String content) {
        inquiryCommentService.createComment(inquiryId, user.getId(), CommentCreateRequest.builder().content(content).build());
    }

    // ── 장바구니 ─────────────────────────────────────────────

    private void carts(List<Branch> branches, Map<String, Item> items) {
        for (Branch branch : branches) {
            User emp = branch.emp(0);
            cartEmpService.addToCart(emp.getId(), new CartAddRequest(items.get("milk").getItemId(), 3));
            cartEmpService.addToCart(emp.getId(), new CartAddRequest(items.get("ice-cup").getItemId(), 1));
        }
    }

    // ── 공통 ─────────────────────────────────────────────────

    private void deposit(DepositAccount account, TransactionType type, long amount, String description,
                         DepositSource source, User requester, User by, LocalDateTime at) {
        if (type == TransactionType.PAYMENT) {
            account.deductBalance(amount);
        } else {
            account.addBalance(amount);
        }
        DepositHistory history = depositHistoryRepository.save(DepositHistory.builder()
                .depositAccount(account).type(type).amount(amount).balanceAfter(account.getBalance())
                .description(description).source(source).processedBy(by == null ? null : by.getId())
                .requestedBy(requester == null ? null : requester.getId())
                .build());
        backdate("deposit_history", history.getId(), at);
    }

    /** 이 매장 재고 이력 중 아직 시각을 옮기지 않은 행을 at으로 옮긴다 */
    private final Map<Long, Long> lastHistoryIdByStore = new HashMap<>();

    private void backdateNewHistories(Branch branch, LocalDateTime at) {
        em.flush();
        Long storeId = branch.store().getId();
        Long after = lastHistoryIdByStore.getOrDefault(storeId, 0L);
        List<Long> ids = jdbc.queryForList(
                "SELECT h.`history_id` FROM `store_stock_history` h JOIN `store_stock` s ON h.`store_stock_id` = s.`store_stock_id` "
                        + "WHERE s.`store_id` = ? AND h.`history_id` > ? ORDER BY h.`history_id`", Long.class, storeId, after);
        for (Long id : ids) {
            backdate("store_stock_history", "history_id", id, at);
            lastHistoryIdByStore.put(storeId, id);
        }
    }

    private void defer(String sql, Object... args) {
        Object[] row = new Object[args.length + 1];
        row[0] = sql;
        System.arraycopy(args, 0, row, 1, args.length);
        deferredUpdates.add(row);
    }

    private void backdate(String table, Long id, LocalDateTime at) {
        backdate(table, "id", id, at);
    }

    private void backdate(String table, String idColumn, Long id, LocalDateTime at) {
        backdates.add(new Backdate(table, idColumn, "created_at", id, at));
    }

    /** 본사 입고 이력은 process_date, 사용 이력은 usage_date가 시각 칼럼이다 */
    private void backdateStock(String table, Long historyId, LocalDateTime at) {
        String column = "stock_usage_history".equals(table) ? "usage_date" : "process_date";
        backdates.add(new Backdate(table, "history_id", column, historyId, at));
    }

    /**
     * 예치금 거래의 '거래 후 잔액'을 날짜 순서대로 다시 매긴다.
     * 거래를 만든 순서와 옮긴 날짜의 순서가 달라(충전은 발주를 다 만든 뒤 만든다), 만들 때의 잔액을 두면 이력이 어긋나 보인다.
     */
    private void settleDepositBalances() {
        Map<Long, Long> balances = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT `id`, `deposit_account_id`, `type`, `amount` FROM `deposit_history` ORDER BY `created_at`, `id`")) {
            long amount = ((Number) row.get("amount")).longValue();
            boolean out = switch (TransactionType.valueOf((String) row.get("type"))) {
                case PAYMENT, CARD_CANCEL -> true;
                case CHARGE, REFUND, CARD_CANCEL_REVERT -> false;
            };
            long balance = balances.merge(((Number) row.get("deposit_account_id")).longValue(), out ? -amount : amount, Long::sum);
            jdbc.update("UPDATE `deposit_history` SET `balance_after` = ? WHERE `id` = ?", balance, row.get("id"));
        }
    }

    /** 서비스가 "지금"으로 남긴 생성 시각을 계획한 시각으로 옮긴다 */
    private void applyBackdates() {
        for (Backdate d : backdates) {
            int updated = jdbc.update("UPDATE `" + d.table() + "` SET `" + d.timeColumn() + "` = ? WHERE `" + d.idColumn() + "` = ?",
                    sqlTime(d.at()), d.id());
            if (updated == 0) {
                log.warn("[데모 데이터] 시각 옮기기 대상 없음: {}#{}", d.table(), d.id());
            }
        }
        for (Object[] row : deferredUpdates) {
            Object[] args = java.util.Arrays.copyOfRange(row, 1, row.length);
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof LocalDateTime t) {
                    args[i] = sqlTime(t);
                }
            }
            jdbc.update((String) row[0], args);
        }
        log.info("[데모 데이터] 생성 시각 {}건·처리 시각 {}건을 지난 날짜로 옮겼습니다.", backdates.size(), deferredUpdates.size());
    }

    private static LocalDateTime notAfter(LocalDateTime t, LocalDateTime limit) {
        return t.isAfter(limit) ? limit : t;
    }

    private static LocalDateTime notBefore(LocalDateTime t, LocalDateTime limit) {
        return t.isBefore(limit) ? limit : t;
    }

    /**
     * JDBC로 직접 쓸 시각. DB 연결이 serverTimezone=UTC라 LocalDateTime을 그대로 넘기면 시간대 변환 없이 저장되고,
     * JPA가 읽을 때는 한국 시각으로 바꿔 9시간 뒤로 보인다. Timestamp로 넘겨 JPA가 쓸 때와 똑같이 변환되게 한다.
     */
    static java.sql.Timestamp sqlTime(LocalDateTime t) {
        return t == null ? null : java.sql.Timestamp.valueOf(t);
    }

    private LocalDateTime daysAgo(int days, int hour) {
        return now.toLocalDate().minusDays(days).atTime(LocalTime.of(Math.min(hour, 22), random.nextInt(60)));
    }

    private static DemoCatalog.Product product(String itemName) {
        return DemoCatalog.PRODUCTS.stream().filter(pr -> pr.name().equals(itemName)).findFirst().orElse(null);
    }
}
