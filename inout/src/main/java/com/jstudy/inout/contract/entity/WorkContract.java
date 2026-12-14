package com.jstudy.inout.contract.entity;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.entity.BaseTimeEntity;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.common.util.EncryptedStringConverter;
import com.jstudy.inout.contract.dto.ContractTerms;
import com.jstudy.inout.contract.dto.PayAccount;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 근로계약서. 당사자는 매장의 점주와 직원이다.
 * <ul>
 *   <li>내용을 고치면 이미 한 서명이 모두 풀린다 — 서명한 사람이 보지 못한 내용에 서명이 붙어 있지 않게</li>
 *   <li>두 사람이 서명한 계약서는 고치지 않는다. 바꾸려면 이 계약서를 이은 변경 계약(previous)을 새로 만든다</li>
 *   <li>매장·사람의 이름과 연락처는 계약할 때의 값을 그대로 둔다. 나중에 매장을 옮기거나 퇴사해도 계약서는 바뀌지 않는다</li>
 * </ul>
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "work_contract", indexes = {
        @Index(name = "idx_work_contract_worker", columnList = "worker_id, status"),
        @Index(name = "idx_work_contract_store", columnList = "store_id, status")
})
public class WorkContract extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "contract_id")
    private Long id;

    @Version
    private Long version;

    /** 내용이 바뀔 때마다 1씩 는다. 서명·수정할 때 화면이 보던 번호와 다르면 거절한다 */
    @Column(nullable = false)
    private int revision;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "worker_id", nullable = false)
    private User worker;

    /** 계약한 매장. 직원이 매장을 옮겨도 그대로라, 그때의 점주가 계속 볼 수 있다 (보존 의무) */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "store_id", nullable = false)
    private Store store;

    /** 변경 계약이면 바로 앞 계약서 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_id")
    private WorkContract previous;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private ContractStatus status;

    // ── 당사자 (계약할 때의 값) ──
    @Column(name = "store_name", nullable = false)
    private String storeName;
    @Column(name = "store_address")
    private String storeAddress;
    @Column(name = "store_phone")
    private String storePhone;
    @Column(name = "worker_name", nullable = false)
    private String workerName;
    @Column(name = "worker_phone")
    private String workerPhone;
    @Column(name = "worker_birthday")
    private LocalDate workerBirthday;

    // ── 계약 내용 ──
    @Column(name = "start_date")
    private LocalDate startDate;
    @Column(name = "end_date")
    private LocalDate endDate;
    @Column(length = 200)
    private String workplace;
    @Column(length = 200)
    private String duty;
    @Column(name = "worker_address", length = 200)
    private String workerAddress;
    @ElementCollection
    @CollectionTable(name = "work_contract_shift", joinColumns = @JoinColumn(name = "contract_id"))
    @OrderColumn(name = "shift_order")
    private List<ContractShift> shifts = new ArrayList<>();
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "weekly_holiday", length = 10)
    private DayOfWeek weeklyHoliday;
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "wage_type", length = 10)
    private WageType wageType;
    private Long wage;
    private Long bonus;
    @Column(name = "other_pay", length = 200)
    private String otherPay;
    @Column(name = "pay_day")
    private Integer payDay;
    /** 임금을 받을 계좌. 2026-12-03 전에 쓴 계약서에는 없다 */
    @Column(name = "bank_name", length = 30)
    private String bankName;
    @Column(name = "account_holder", length = 50)
    private String accountHolder;
    /** 암호화해 저장한다 */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "account_number", length = 255)
    private String accountNumber;
    @Column(name = "employment_insurance", nullable = false)
    private boolean employmentInsurance;
    @Column(name = "accident_insurance", nullable = false)
    private boolean accidentInsurance;
    @Column(name = "national_pension", nullable = false)
    private boolean nationalPension;
    @Column(name = "health_insurance", nullable = false)
    private boolean healthInsurance;
    @Column(name = "extra_terms", length = 1000)
    private String extraTerms;

    // ── 서명 ──
    /** 손으로 그린 서명 그림 (data:image/png;base64,…). 길어서 MySQL에서는 MEDIUMTEXT가 된다. 목록 조회에서는 읽지 않는다 */
    @Column(name = "worker_signature", length = 200_000)
    private String workerSignature;
    @Column(name = "worker_signed_at")
    private LocalDateTime workerSignedAt;
    @Column(name = "owner_signature", length = 200_000)
    private String ownerSignature;
    @Column(name = "owner_signed_at")
    private LocalDateTime ownerSignedAt;
    @Column(name = "owner_name")
    private String ownerName;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private User owner;
    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    /** 직원이 서명해 점주에게 보낸 적이 있는가. 보내기 전에 지운 초안은 점주·본사에게 보이지 않는다 */
    @Column(nullable = false)
    private boolean sent;

    /** 직원이 새로 쓰기 시작한 계약서 */
    public static WorkContract draft(User worker, ContractTerms terms, WorkContract previous) {
        WorkContract c = new WorkContract();
        c.worker = worker;
        c.store = worker.getStore();
        c.workerName = worker.getName();
        c.workerPhone = worker.getPhone();
        c.workerBirthday = worker.getBirthday();
        c.previous = previous;
        c.status = ContractStatus.DRAFT;
        c.copyStore();
        c.apply(terms);
        return c;
    }

    /** 체결된 계약서를 고친 변경 계약. 앞 계약은 이 계약서가 체결될 때까지 그대로 유효하다 */
    public static WorkContract revisionOf(WorkContract signed, ContractTerms terms) {
        if (signed.getStatus() != ContractStatus.SIGNED) {
            throw new InoutException(ErrorCode.INVALID_CONTRACT_STATUS);
        }
        WorkContract c = new WorkContract();
        c.worker = signed.getWorker();
        c.store = signed.getStore();
        c.workerName = signed.getWorkerName();
        c.workerPhone = signed.getWorker().getPhone();
        c.workerBirthday = signed.getWorkerBirthday();
        c.previous = signed;
        c.status = ContractStatus.WAITING_WORKER;
        c.sent = true;
        c.copyStore();
        c.apply(terms);
        return c;
    }

    private void copyStore() {
        this.storeName = store.getName();
        this.storeAddress = store.getAddress();
        this.storePhone = store.getPhone();
    }

    /** 내용을 바꾼다. 쓰는 중이 아니면 서명이 모두 풀리고 직원 확인부터 다시 한다 */
    public void edit(ContractTerms terms) {
        if (!ContractStatus.OPEN.contains(status)) {
            throw new InoutException(ErrorCode.INVALID_CONTRACT_STATUS, "서명이 끝났거나 닫힌 계약서는 고칠 수 없습니다.");
        }
        apply(terms);
        if (status != ContractStatus.DRAFT) {
            workerSignature = null;
            workerSignedAt = null;
            ownerSignature = null;
            ownerSignedAt = null;
            ownerName = null;
            owner = null;
            status = ContractStatus.WAITING_WORKER;
        }
    }

    public void signByWorker(String signature, LocalDateTime at) {
        requireOpen();
        if (workerSignedAt != null) {
            throw new InoutException(ErrorCode.CONTRACT_ALREADY_SIGNED);
        }
        workerSignature = signature;
        workerSignedAt = at;
        sent = true;
        settle(at);
    }

    public void signByOwner(User signer, String signature, LocalDateTime at) {
        if (!status.isWaiting()) {
            throw new InoutException(ErrorCode.INVALID_CONTRACT_STATUS);
        }
        if (ownerSignedAt != null) {
            throw new InoutException(ErrorCode.CONTRACT_ALREADY_SIGNED);
        }
        owner = signer;
        ownerName = signer.getName();
        ownerSignature = signature;
        ownerSignedAt = at;
        settle(at);
    }

    /** 두 사람이 모두 서명하면 체결되고, 앞 계약은 지난 계약이 된다 */
    private void settle(LocalDateTime at) {
        if (workerSignedAt == null) {
            status = ContractStatus.WAITING_WORKER;
        } else if (ownerSignedAt == null) {
            status = ContractStatus.WAITING_OWNER;
        } else {
            status = ContractStatus.SIGNED;
            completedAt = at;
            if (previous != null) {
                previous.replace();
            }
        }
    }

    /** 앞 계약은 나중에 불러오는 프록시일 수 있어, 필드가 아니라 메서드로 바꿔야 저장된다 */
    protected void replace() {
        if (status == ContractStatus.SIGNED) {
            status = ContractStatus.REPLACED;
        }
    }

    public void cancel() {
        requireOpen();
        status = ContractStatus.CANCELLED;
    }

    private void requireOpen() {
        if (!ContractStatus.OPEN.contains(status)) {
            throw new InoutException(ErrorCode.INVALID_CONTRACT_STATUS);
        }
    }

    private void apply(ContractTerms t) {
        startDate = t.startDate();
        endDate = t.endDate();
        workplace = trim(t.workplace());
        duty = trim(t.duty());
        workerAddress = trim(t.workerAddress());
        shifts.clear();
        t.shifts().forEach(s -> shifts.add(new ContractShift(s.day(), s.start(), s.end(), s.breakMinutes())));
        weeklyHoliday = t.weeklyHoliday();
        wageType = t.wageType();
        wage = t.wage();
        bonus = t.bonus();
        otherPay = trim(t.otherPay());
        payDay = t.payDay();
        bankName = t.payAccount().bankName();
        accountHolder = t.payAccount().holder();
        accountNumber = t.payAccount().number();
        employmentInsurance = t.employmentInsurance();
        accidentInsurance = t.accidentInsurance();
        nationalPension = t.nationalPension();
        healthInsurance = t.healthInsurance();
        extraTerms = trim(t.extraTerms());
        revision++;
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public ContractTerms terms() {
        return new ContractTerms(startDate, endDate, workplace, duty, workerAddress,
                shifts.stream().map(s -> new ContractTerms.Shift(s.getDay(), s.getStart(), s.getEnd(), s.getBreakMinutes())).toList(),
                weeklyHoliday, wageType, wage, bonus, otherPay, payDay, new PayAccount(bankName, accountHolder, accountNumber),
                employmentInsurance, accidentInsurance, nationalPension, healthInsurance, extraTerms);
    }
}
