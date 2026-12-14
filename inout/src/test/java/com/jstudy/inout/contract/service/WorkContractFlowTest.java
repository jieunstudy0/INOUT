package com.jstudy.inout.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.auth.entity.Role;
import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.entity.UserRole;
import com.jstudy.inout.common.auth.repository.RoleRepository;
import com.jstudy.inout.common.auth.repository.StoreRepository;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.auth.repository.UserRoleRepository;
import com.jstudy.inout.common.mail.config.MailComponent;
import com.jstudy.inout.contract.dto.ContractDtos;
import com.jstudy.inout.contract.dto.ContractDtos.Detail;
import com.jstudy.inout.contract.dto.ContractTerms;
import com.jstudy.inout.contract.dto.PayAccount;
import com.jstudy.inout.contract.entity.ContractAction;
import com.jstudy.inout.contract.entity.ContractStatus;
import com.jstudy.inout.contract.entity.WorkContract;
import com.jstudy.inout.contract.repository.WorkContractLogRepository;
import com.jstudy.inout.contract.repository.WorkContractRepository;
import com.jstudy.inout.contract.service.WorkContractService.Actor;
import com.jstudy.inout.contract.service.WorkContractService.Filter;
import jakarta.persistence.EntityManager;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 근로계약서: 작성 → 서명 → 체결 → 변경 계약, 그리고 누가 무엇을 할 수 있는지 */
@SpringBootTest
@ActiveProfiles("test")
class WorkContractFlowTest {

    private static final String SIGNATURE = "data:image/png;base64,"
            + Base64.getEncoder().encodeToString(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2, 3});

    @MockBean private MailComponent mailComponent;
    @Autowired private WorkContractService service;
    @Autowired private WorkContractRepository contractRepository;
    @Autowired private WorkContractLogRepository logRepository;
    @Autowired private StoreRepository storeRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserRoleRepository userRoleRepository;
    @Autowired private PlatformTransactionManager tm;
    @Autowired private EntityManager entityManager;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private TransactionTemplate tx;
    private Store store;
    private Store other;
    private User workerUser;
    private User ownerUser;
    private User hqUser;
    private Actor worker;
    private Actor owner;
    private Actor otherOwner;
    private Actor hq;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(tm);
        store = storeRepository.save(Store.builder().name("계약점" + suffix).address("서울 마포구 1").phone("02-1").build());
        other = storeRepository.save(Store.builder().name("다른점" + suffix).address("서울 강남구 2").build());
        workerUser = user("worker", store);
        ownerUser = user("owner", store);
        hqUser = user("hq", null);
        Role employee = roleRepository.findByRoleName("ROLE_EMPLOYEE").orElseGet(() -> roleRepository.save(Role.builder().roleName("ROLE_EMPLOYEE").build()));
        tx.executeWithoutResult(s -> userRoleRepository.save(UserRole.builder()
                .user(userRepository.findById(workerUser.getId()).orElseThrow()).role(roleRepository.findById(employee.getRoleId()).orElseThrow()).build()));
        worker = Actor.worker(workerUser.getId());
        owner = Actor.owner(ownerUser.getId(), store.getId());
        otherOwner = Actor.owner(hqUser.getId(), other.getId());
        hq = Actor.hq(hqUser.getId());
    }

    @AfterEach
    void tearDown() {
        tx.executeWithoutResult(s -> {
            List<WorkContract> mine = contractRepository.findAll().stream().filter(c -> c.getWorker().getId().equals(workerUser.getId()))
                    .sorted(Comparator.comparing(WorkContract::getId).reversed()).toList();   // 변경 계약부터 지운다
            for (WorkContract c : mine) {
                logRepository.deleteAll(logRepository.findAllByContract_IdOrderByIdAsc(c.getId()));
                contractRepository.delete(c);
                contractRepository.flush();
            }
            userRoleRepository.deleteAll(userRoleRepository.findAll().stream().filter(r -> r.getUser().getId().equals(workerUser.getId())).toList());
        });
        userRepository.deleteAllById(List.of(workerUser.getId(), ownerUser.getId(), hqUser.getId()));
        storeRepository.deleteAllById(List.of(store.getId(), other.getId()));
    }

    @Test
    @DisplayName("직원이 쓰고 서명 → 점주가 서명하면 체결된다. 쓰는 동안은 직원에게만 보인다")
    void write_sign_complete() {
        Detail d = service.create(workerUser.getId());
        assertThat(d.status()).isEqualTo(ContractStatus.DRAFT);
        assertThat(d.terms().workplace()).contains(store.getName());
        for (Actor outsider : List.of(owner, hq)) {
            assertCode(() -> service.getDetail(outsider, d.id()), "CONTRACT_NOT_FOUND");
            assertThat(list(outsider)).isEmpty();
        }
        assertCode(() -> service.sign(worker, d.id(), sign(d)), "INVALID_CONTRACT_TERMS");   // 아직 비어 있다

        Detail written = service.edit(worker, d.id(), new ContractDtos.EditRequest(d.revision(), terms(11_000L), null));
        assertThat(written.problems()).isEmpty();
        Detail sent = service.sign(worker, d.id(), sign(written));
        assertThat(sent.status()).isEqualTo(ContractStatus.WAITING_OWNER);
        assertThat(sent.canSign()).as("이미 서명했다").isFalse();
        assertThat(list(owner)).extracting(ContractDtos.Row::id).containsExactly(d.id());

        Detail done = service.sign(owner, d.id(), sign(sent));
        assertThat(done.status()).isEqualTo(ContractStatus.SIGNED);
        assertThat(done.completedAt()).isNotNull();
        assertThat(done.ownerSign().name()).isEqualTo("owner");
        assertThat(done.logs()).extracting(ContractDtos.Log::action).containsExactly(ContractAction.SIGNED, ContractAction.SIGNED, ContractAction.COMPLETED);
        assertCode(() -> service.cancel(owner, d.id(), "취소"), "INVALID_CONTRACT_STATUS");
    }

    @Test
    @DisplayName("본사가 고치면 이유와 바뀐 항목이 남고 서명이 모두 풀린다. 본사는 서명·취소할 수 없다")
    void hqEdit_clearsSignatures() {
        Detail sent = sentContract();
        assertCode(() -> service.edit(hq, sent.id(), new ContractDtos.EditRequest(sent.revision(), terms(12_000L), " ")), "CONTRACT_REASON_REQUIRED");
        assertCode(() -> service.edit(hq, sent.id(), new ContractDtos.EditRequest(sent.revision(), terms(11_000L), "그대로")), "CONTRACT_NOT_CHANGED");
        assertCode(() -> service.edit(hq, sent.id(), new ContractDtos.EditRequest(sent.revision(), terms(9_000L), "내림")), "INVALID_CONTRACT_TERMS");
        assertCode(() -> service.sign(hq, sent.id(), sign(sent)), "INVALID_CONTRACT_STATUS");
        assertCode(() -> service.cancel(hq, sent.id(), "취소"), "INVALID_CONTRACT_STATUS");
        assertThat(service.getDetail(worker, sent.id()).workerSign()).as("거절된 시도는 서명을 풀지 않는다").isNotNull();

        Detail edited = service.edit(hq, sent.id(), new ContractDtos.EditRequest(sent.revision(), terms(12_000L), "시급 인상"));
        assertThat(edited.status()).isEqualTo(ContractStatus.WAITING_WORKER);
        assertThat(edited.workerSign()).isNull();
        assertThat(edited.canSign()).isFalse();
        ContractDtos.Log log = edited.logs().get(edited.logs().size() - 1);
        assertThat(log.reason()).isEqualTo("시급 인상");
        assertThat(log.changes()).containsExactly("임금: 시급 11,000원 → 시급 12,000원");

        // 점주가 예전 화면을 보고 서명하면 거절된다
        assertCode(() -> service.sign(owner, sent.id(), sign(sent)), "CONTRACT_REVISION_CHANGED");
        Detail ownerSigned = service.sign(owner, sent.id(), sign(edited));
        assertThat(ownerSigned.status()).as("직원이 아직 서명하지 않았다").isEqualTo(ContractStatus.WAITING_WORKER);
        assertThat(service.sign(worker, sent.id(), sign(edited)).status()).isEqualTo(ContractStatus.SIGNED);
    }

    @Test
    @DisplayName("점주가 먼저 서명한 뒤 직원이 고치면 점주 서명도 풀린다 (점주가 보지 못한 내용으로 체결되지 않게)")
    void workerEdit_clearsOwnerSignature() {
        Detail sent = sentContract();
        Detail edited = service.edit(owner, sent.id(), new ContractDtos.EditRequest(sent.revision(), terms(11_500L), "시급 조정"));
        Detail ownerSigned = service.sign(owner, sent.id(), sign(edited));
        assertThat(ownerSigned.ownerSign()).isNotNull();

        Detail counter = service.edit(worker, sent.id(), new ContractDtos.EditRequest(ownerSigned.revision(), terms(15_000L), "더 받고 싶습니다"));
        assertThat(counter.ownerSign()).isNull();
        assertThat(service.sign(worker, sent.id(), sign(counter)).status()).as("점주가 다시 서명해야 체결된다").isEqualTo(ContractStatus.WAITING_OWNER);
    }

    @Test
    @DisplayName("체결된 계약서를 고치면 원본은 그대로 두고 변경 계약이 생긴다. 변경 계약이 체결돼야 원본이 지난 계약이 된다")
    void revise_keepsOriginal() {
        Detail first = signedContract();
        Detail revised = service.edit(owner, first.id(), new ContractDtos.EditRequest(first.revision(), terms(12_500L), "내년 시급"));
        assertThat(revised.id()).isNotEqualTo(first.id());
        assertThat(revised.previousId()).isEqualTo(first.id());
        assertThat(revised.ownerSign()).isNull();

        Detail original = service.getDetail(worker, first.id());
        assertThat(original.status()).isEqualTo(ContractStatus.SIGNED);
        assertThat(original.terms().wage()).isEqualTo(11_000L);
        assertThat(original.workerSign()).isNotNull();
        assertThat(original.canEdit()).as("변경 계약이 끝나기 전에는 또 만들 수 없다").isFalse();
        assertCode(() -> service.edit(hq, first.id(), new ContractDtos.EditRequest(first.revision(), terms(13_000L), "또")), "CONTRACT_IN_PROGRESS");
        assertCode(() -> service.create(workerUser.getId()), "CONTRACT_IN_PROGRESS");

        service.sign(owner, revised.id(), sign(revised));
        service.sign(worker, revised.id(), sign(revised));
        assertThat(service.getDetail(owner, first.id()).status()).isEqualTo(ContractStatus.REPLACED);
        assertCode(() -> service.edit(hq, first.id(), new ContractDtos.EditRequest(first.revision(), terms(13_000L), "옛것")), "INVALID_CONTRACT_STATUS");
    }

    @Test
    @DisplayName("변경 계약을 취소하면 원래 계약이 그대로 유효하다")
    void cancelRevision_originalStays() {
        Detail first = signedContract();
        Detail revised = service.edit(worker, first.id(), new ContractDtos.EditRequest(first.revision(), terms(12_500L), "요일 변경"));
        assertCode(() -> service.cancel(owner, revised.id(), null), "CONTRACT_REASON_REQUIRED");
        service.cancel(owner, revised.id(), "합의 안 됨");
        assertThat(service.getDetail(owner, first.id()).status()).isEqualTo(ContractStatus.SIGNED);
        assertThat(service.getDetail(owner, first.id()).canEdit()).isTrue();
    }

    @Test
    @DisplayName("직원은 본인 것, 점주는 자기 매장 것만 보고 고치고 서명한다. 본사는 모두 본다")
    void access() {
        Detail sent = sentContract();
        Actor stranger = Actor.worker(ownerUser.getId());
        for (Runnable r : List.<Runnable>of(() -> service.getDetail(stranger, sent.id()), () -> service.sign(stranger, sent.id(), sign(sent)),
                () -> service.cancel(stranger, sent.id(), "x"))) {
            assertCode(r, "NOT_OWNER");
        }
        for (Runnable r : List.<Runnable>of(() -> service.getDetail(otherOwner, sent.id()), () -> service.sign(otherOwner, sent.id(), sign(sent)),
                () -> service.edit(otherOwner, sent.id(), new ContractDtos.EditRequest(sent.revision(), terms(12_000L), "x")))) {
            assertCode(r, "CROSS_STORE_FORBIDDEN");
        }
        assertThat(service.getList(otherOwner, new Filter(null, store.getId(), null, null), PageRequest.of(0, 10))).isEmpty();
        assertThat(service.getList(hq, new Filter(workerUser.getId(), store.getId(), List.of(ContractStatus.WAITING_OWNER), "work"), PageRequest.of(0, 10)))
                .extracting(ContractDtos.Row::id).containsExactly(sent.id());
        assertThat(service.getDetail(hq, sent.id()).canSign()).isFalse();
    }

    @Test
    @DisplayName("매장을 옮겨도 예전 매장의 점주가 그 계약서를 계속 본다")
    void transfer_keepsOldStore() {
        Detail signed = signedContract();
        tx.executeWithoutResult(s -> {
            User u = userRepository.findById(workerUser.getId()).orElseThrow();
            u.updateInfo(u.getPhone(), storeRepository.findById(other.getId()).orElseThrow());
        });
        assertThat(service.getDetail(owner, signed.id()).storeName()).isEqualTo(store.getName());
        assertCode(() -> service.getDetail(otherOwner, signed.id()), "CROSS_STORE_FORBIDDEN");
        Detail fresh = service.create(workerUser.getId());
        assertThat(fresh.previousId()).as("새 매장에서는 새 계약이다").isNull();
        assertThat(fresh.storeName()).isEqualTo(other.getName());
    }

    @Test
    @DisplayName("서명은 동의하고 PNG 그림이어야 한다. 쓰다 지운 초안은 점주에게 보이지 않는다")
    void signature_and_discardedDraft() {
        Detail d = service.create(workerUser.getId());
        Detail w = service.edit(worker, d.id(), new ContractDtos.EditRequest(d.revision(), terms(11_000L), null));
        assertCode(() -> service.sign(worker, d.id(), new ContractDtos.SignRequest(w.revision(), SIGNATURE, false)), "CONTRACT_AGREE_REQUIRED");
        String big = "data:image/png;base64," + "A".repeat(200_000);
        for (String bad : List.of("https://evil.example/x.png", "data:image/svg+xml;base64,PHN2Zz4=", "data:image/png;base64,AAAA", "data:image/png;base64,%%%", big)) {
            assertCode(() -> service.sign(worker, d.id(), new ContractDtos.SignRequest(w.revision(), bad, true)), "INVALID_SIGNATURE");
        }
        service.cancel(worker, d.id(), null);
        assertCode(() -> service.getDetail(owner, d.id()), "CONTRACT_NOT_FOUND");
        assertThat(list(owner)).isEmpty();
        assertThat(list(worker)).hasSize(1);
    }

    @Test
    @DisplayName("계약서를 쓰지 않은 직원만 작성 요청 대상이다")
    void missingWorkers() {
        assertThat(service.getWorkersWithoutContract(store.getId())).extracting(ContractDtos.MissingWorker::userId).containsExactly(workerUser.getId());
        service.requestWriting(ownerUser.getId(), store.getId(), workerUser.getId());
        assertCode(() -> service.requestWriting(hqUser.getId(), other.getId(), workerUser.getId()), "INVALID_CONTRACT_STATUS");
        sentContract();
        assertThat(service.getWorkersWithoutContract(store.getId())).isEmpty();
    }

    @Test
    @DisplayName("새로 쓰기를 동시에 여러 번 눌러도 하나만 만들어진다")
    void createTwice_onlyOne() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        List<java.util.concurrent.Future<?>> jobs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            jobs.add(pool.submit(() -> {
                go.await();
                try {
                    service.create(workerUser.getId());
                    ok.incrementAndGet();
                } catch (RuntimeException expected) {
                    // 먼저 만든 것이 있어 거절된 요청
                }
                return null;
            }));
        }
        go.countDown();
        for (var job : jobs) {
            job.get();
        }
        pool.shutdown();
        assertThat(ok.get()).isEqualTo(1);
        assertThat(list(worker)).hasSize(1);
    }

    @Test
    @DisplayName("임금 계좌는 암호화해 저장하고, 점주·본사는 볼 수만 있다")
    void payAccount_encrypted_onlyWorkerEdits() {
        Detail sent = sentContract();
        PayAccount mine = ContractRulesTest.ACCOUNT;
        String stored = (String) tx.execute(t -> entityManager.createNativeQuery("select \"account_number\" from \"work_contract\" where \"contract_id\" = " + sent.id()).getSingleResult());
        assertThat(stored).doesNotContain(mine.number()).doesNotContain("234567");
        assertThat(service.getDetail(owner, sent.id()).terms().payAccount()).isEqualTo(mine);
        assertThat(service.getDetail(hq, sent.id()).terms().payAccount()).isEqualTo(mine);

        PayAccount stolen = new PayAccount("다른은행", "다른사람", "9999999999");
        for (Actor outsider : List.of(owner, hq)) {
            assertCode(() -> service.edit(outsider, sent.id(), new ContractDtos.EditRequest(sent.revision(), terms(11_000L).withPayAccount(stolen), "계좌 바꿈")), "CONTRACT_NOT_CHANGED");
        }
        Detail edited = service.edit(owner, sent.id(), new ContractDtos.EditRequest(sent.revision(), terms(12_000L).withPayAccount(stolen), "시급 인상"));
        assertThat(edited.terms().payAccount()).isEqualTo(mine);
        assertThat(edited.logs().get(edited.logs().size() - 1).changes()).containsExactly("임금: 시급 11,000원 → 시급 12,000원");
    }

    @Test
    @DisplayName("직원이 계좌를 바꾸면 기록에는 뒤 네 자리만 남는다. 뒤 네 자리가 같아도 바뀐 것으로 본다")
    void payAccount_logMasked() {
        Detail sent = sentContract();
        ContractTerms changed = terms(11_000L).withPayAccount(new PayAccount("국민은행", "홍길동", "999999-01-234567"));

        Detail edited = service.edit(worker, sent.id(), new ContractDtos.EditRequest(sent.revision(), changed, "계좌 바꿈"));

        assertThat(edited.terms().payAccount().number()).isEqualTo("999999-01-234567");
        assertThat(edited.logs().get(edited.logs().size() - 1).changes()).containsExactly("임금 계좌번호: ****4567 → ****4567");
        assertThat(edited.status()).as("점주가 볼 내용이 바뀌었으니 직원 서명부터 다시").isEqualTo(ContractStatus.WAITING_WORKER);
    }

    @Test
    @DisplayName("계좌가 없는 예전 계약서: 점주는 다른 내용을 고칠 수 있지만, 직원이 계좌를 적기 전에는 서명할 수 없다")
    void payAccount_missingInOldContract() {
        Detail signed = signedContract();
        tx.executeWithoutResult(t -> entityManager.createQuery("update WorkContract c set c.bankName = null, c.accountHolder = null, c.accountNumber = null where c.id = :id")
                .setParameter("id", signed.id()).executeUpdate());

        Detail revised = service.edit(owner, signed.id(), new ContractDtos.EditRequest(signed.revision(), terms(12_000L), "시급 인상"));
        assertThat(revised.problems()).extracting(ContractRules.Problem::field).containsOnly("payAccount");
        assertCode(() -> service.sign(worker, revised.id(), sign(revised)), "INVALID_CONTRACT_TERMS");
        assertCode(() -> service.sign(owner, revised.id(), sign(revised)), "INVALID_CONTRACT_TERMS");

        Detail filled = service.edit(worker, revised.id(), new ContractDtos.EditRequest(revised.revision(), terms(12_000L), "계좌 적음"));
        assertThat(filled.problems()).isEmpty();
        assertThat(service.sign(worker, revised.id(), sign(filled)).status()).isEqualTo(ContractStatus.WAITING_OWNER);
    }

    // ── 도우미 ──

    private Detail sentContract() {
        Detail d = service.create(workerUser.getId());
        Detail w = service.edit(worker, d.id(), new ContractDtos.EditRequest(d.revision(), terms(11_000L), null));
        return service.sign(worker, d.id(), sign(w));
    }

    private Detail signedContract() {
        Detail sent = sentContract();
        return service.sign(owner, sent.id(), sign(sent));
    }

    private static ContractDtos.SignRequest sign(Detail d) {
        return new ContractDtos.SignRequest(d.revision(), SIGNATURE, true);
    }

    private static ContractTerms terms(long wage) {
        return ContractRulesTest.terms(LocalDate.of(2026, 12, 7), wage, DayOfWeek.SUNDAY, ContractRulesTest.shift(DayOfWeek.MONDAY, 9, 18, 60));
    }

    private List<ContractDtos.Row> list(Actor actor) {
        return service.getList(actor, new Filter(actor == worker ? null : workerUser.getId(), null, null, null), PageRequest.of(0, 10)).getContent();
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).extracting("resultCode").isEqualTo(code);
    }

    private User user(String name, Store s) {
        return userRepository.save(User.builder().email(name + "-" + suffix + "@inout-test.com").password("pw").name(name)
                .phone("010-1111-2222").birthday(LocalDate.of(2000, 1, 1)).store(s).build());
    }
}
