package com.jstudy.inout.leave.service;

import com.jstudy.inout.notification.service.Notifier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.auth.repository.UserRepository;
import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.leave.repository.AnnualLeaveRepository;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("jpa-slice")
@Import({JpaAuditConfig.class, AnnualLeaveService.class, Notifier.class})
class AnnualLeaveServiceTest {

    @Autowired
    private TestEntityManager em;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AnnualLeaveRepository annualLeaveRepository;

    @Autowired
    private AnnualLeaveService annualLeaveService;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private Store store;
    private User employee;
    private User admin;

    @BeforeEach
    void setUp() {
        store = Store.builder()
                .name("테스트매장")
                .address("서울시 강남구 테헤란로 1")
                .build();
        em.persist(store);

        employee = User.builder()
                .email("emp@test.com")
                .password("pw")
                .name("직원1")
                .phone("010-0000-0001")
                .birthday(LocalDate.of(1995, 1, 1))
                .store(store)
                .deleted(false)
                .build();
        em.persist(employee);

        admin = User.builder()
                .email("admin@test.com")
                .password("pw")
                .name("관리자1")
                .phone("010-0000-0002")
                .birthday(LocalDate.of(1985, 1, 1))
                .store(store)
                .deleted(false)
                .build();
        em.persist(admin);

        em.flush();
        em.clear();
    }

    /** 지난 날짜로는 신청할 수 없으므로 늘 내년 날짜를 쓴다 */
    private static LocalDate day(int month, int dayOfMonth) {
        return LocalDate.of(LocalDate.now().getYear() + 1, month, dayOfMonth);
    }

    private AnnualLeaveDto.CreateRequest createRequest(LocalDate start, LocalDate end) {
        return AnnualLeaveDto.CreateRequest.builder()
                .startDate(start)
                .endDate(end)
                .type(LeaveType.ANNUAL)
                .reason("개인 사유")
                .build();
    }

    @Test
    @DisplayName("연차 신청 성공 - PENDING 상태로 저장된다")
    void submitLeave_success() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));

        AnnualLeave saved = annualLeaveRepository.findById(leaveId).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(LeaveStatus.PENDING);
        assertThat(saved.getUser().getId()).isEqualTo(employee.getId());
        assertThat(saved.getType()).isEqualTo(LeaveType.ANNUAL);
    }

    @Test
    @DisplayName("지난 날짜는 병가만 신청할 수 있고, 반차는 하루만 된다. 오늘은 모두 신청할 수 있다")
    void submitLeave_checksDate() {
        LocalDate today = LocalDate.now();

        assertRefused(today.minusDays(1), today.minusDays(1), LeaveType.ANNUAL, "병가만");
        assertRefused(today.minusDays(1), today.plusDays(1), LeaveType.ANNUAL, "병가만");
        assertRefused(today.minusDays(1), today.minusDays(1), LeaveType.HALF_DAY, "병가만");
        assertRefused(today.plusDays(1), today.plusDays(2), LeaveType.HALF_DAY, "하루만");
        assertThat(annualLeaveRepository.count()).isZero();

        assertThat(submit(today.minusDays(3), today.minusDays(2), LeaveType.SICK)).isNotNull();
        assertThat(submit(today, today, LeaveType.ANNUAL)).isNotNull();
        assertThat(submit(today.plusDays(1), today.plusDays(1), LeaveType.HALF_DAY)).isNotNull();
    }

    private Long submit(LocalDate start, LocalDate end, LeaveType type) {
        return annualLeaveService.submitLeave(employee.getId(),
                AnnualLeaveDto.CreateRequest.builder().startDate(start).endDate(end).type(type).build());
    }

    private void assertRefused(LocalDate start, LocalDate end, LeaveType type, String message) {
        assertThatThrownBy(() -> submit(start, end, type)).isInstanceOf(InoutException.class).hasMessageContaining(message);
    }

    @Test
    @DisplayName("연차 신청 실패 - 시작일이 종료일보다 늦으면 예외가 발생한다")
    void submitLeave_fail_invalidPeriod() {
        assertThatThrownBy(() -> annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 10), day(8, 5))))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("시작일은 종료일보다 늦을 수 없습니다.");
    }

    @Test
    @DisplayName("연차 신청 실패 - 기존 신청 기간과 겹치면 예외가 발생한다")
    void submitLeave_fail_overlapping() {
        annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 7)));

        assertThatThrownBy(() -> annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 5), day(8, 9))))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("이미 신청된 연차 기간과 겹칩니다.");
    }

    @Test
    @DisplayName("연차 신청 성공 - 반려된 기존 신청 기간과는 겹쳐도 허용된다")
    void submitLeave_success_overlapWithRejectedIsAllowed() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(9, 1), day(9, 3)));
        AnnualLeave leave = annualLeaveRepository.findById(leaveId).orElseThrow();
        leave.reject(admin, "일정 조율 불가");
        em.flush();
        em.clear();

        Long newLeaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(9, 1), day(9, 3)));

        assertThat(newLeaveId).isNotNull();
    }

    @Test
    @DisplayName("연차 처리 실패 - 반려 처리 시 반려 사유가 없으면 예외가 발생한다")
    void processLeave_fail_rejectReasonRequired() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));

        AnnualLeaveDto.ProcessRequest request = AnnualLeaveDto.ProcessRequest.builder()
                .status(LeaveStatus.REJECTED)
                .build();

        assertThatThrownBy(() -> annualLeaveService.processLeave(leaveId, admin.getId(), request))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("반려 사유를 입력해야 합니다.");
    }

    @Test
    @DisplayName("연차 처리 성공 - 반려 사유와 함께 반려 처리된다")
    void processLeave_success_reject() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));

        AnnualLeaveDto.ProcessRequest request = AnnualLeaveDto.ProcessRequest.builder()
                .status(LeaveStatus.REJECTED)
                .rejectReason("업무 공백 우려")
                .build();

        AnnualLeaveDto.DetailResponse response = annualLeaveService.processLeave(leaveId, admin.getId(), request);

        assertThat(response.getStatus()).isEqualTo(LeaveStatus.REJECTED);
        assertThat(response.getRejectReason()).isEqualTo("업무 공백 우려");
    }

    @Test
    @DisplayName("연차 처리 성공 - 승인 처리된다")
    void processLeave_success_approve() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));

        AnnualLeaveDto.ProcessRequest request = AnnualLeaveDto.ProcessRequest.builder()
                .status(LeaveStatus.APPROVED)
                .build();

        AnnualLeaveDto.DetailResponse response = annualLeaveService.processLeave(leaveId, admin.getId(), request);

        assertThat(response.getStatus()).isEqualTo(LeaveStatus.APPROVED);
    }

    @Test
    @DisplayName("연차 보류 실패 - 보류 사유가 없으면 HOLD_REASON_REQUIRED이고 대기 상태 그대로다")
    void processLeave_hold_requiresReason() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));

        assertThatThrownBy(() -> annualLeaveService.processLeave(leaveId, admin.getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(LeaveStatus.HOLD).holdReason("  ").build()))
                .isInstanceOf(InoutException.class)
                .extracting("code").isEqualTo(com.jstudy.inout.common.exception.ErrorCode.HOLD_REASON_REQUIRED);
        assertThat(annualLeaveService.getMyLeaveDetail(employee.getId(), leaveId).getStatus()).isEqualTo(LeaveStatus.PENDING);
    }

    @Test
    @DisplayName("연차 보류 → 승인 - 보류 사유가 남았다가 승인하면 지워진다")
    void processLeave_hold_thenApprove() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));

        AnnualLeaveDto.DetailResponse held = annualLeaveService.processLeave(leaveId, admin.getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(LeaveStatus.HOLD).holdReason(" 그 주 인원 확인 중 ").build());
        assertThat(held.getStatus()).isEqualTo(LeaveStatus.HOLD);
        assertThat(held.getHoldReason()).isEqualTo("그 주 인원 확인 중");

        AnnualLeaveDto.DetailResponse approved = annualLeaveService.processLeave(leaveId, admin.getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(LeaveStatus.APPROVED).build());
        assertThat(approved.getStatus()).isEqualTo(LeaveStatus.APPROVED);
        assertThat(approved.getHoldReason()).isNull();
    }

    @Test
    @DisplayName("본사 연차 현황 - 연차를 쓴 매장이 함께 나오고, 직원이 다른 매장으로 옮겨도 그대로다. 매장으로 거를 수 있다")
    void hqList_showsStoreWhereLeaveWasUsed() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));
        Store other = Store.builder().name("다른매장").address("부산").build();
        em.persist(other);
        // 직원이 다른 매장으로 옮겼다
        em.getEntityManager().createQuery("UPDATE User u SET u.store = :s WHERE u.id = :id")
                .setParameter("s", other).setParameter("id", employee.getId()).executeUpdate();
        em.flush();
        em.clear();

        var all = annualLeaveService.getLeaveListForHq(null, filter(null, null, null), PageRequest.of(0, 10)).getContent();
        assertThat(all).filteredOn(i -> i.getLeaveId().equals(leaveId)).singleElement()
                .satisfies(i -> assertThat(i.getStoreName()).isEqualTo("테스트매장"));

        assertThat(annualLeaveService.getLeaveListForHq(store.getId(), filter(null, null, null), PageRequest.of(0, 10)).getContent())
                .extracting(AnnualLeaveDto.ListItem::getLeaveId).contains(leaveId);
        assertThat(annualLeaveService.getLeaveListForHq(other.getId(), filter(null, null, null), PageRequest.of(0, 10)).getContent())
                .isEmpty();
    }

    private static AnnualLeaveService.Filter filter(LeaveStatus status, LeaveType type, String keyword) {
        return new AnnualLeaveService.Filter(status, type, keyword);
    }

    private User worker(String name, Store s) {
        User u = User.builder().email(name + "@test.com").password("pw").name(name).phone("010-1111-1111")
                .birthday(LocalDate.of(1999, 1, 1)).store(s).deleted(false).build();
        em.persist(u);
        return u;
    }

    private Long leave(User u, LeaveType type, int day) {
        return annualLeaveService.submitLeave(u.getId(), AnnualLeaveDto.CreateRequest.builder()
                .startDate(day(10, day)).endDate(day(10, day)).type(type).reason("사유").build());
    }

    @Test
    @DisplayName("연차 검색 - 직원 이름·종류·상태·매장을 함께 쓰면 모두 맞는 것만 나오고, 전체 건수도 같다")
    void search_combinesConditions() {
        Store other = Store.builder().name("다른매장").address("부산").build();
        em.persist(other);
        User kim = worker("김하늘", store);
        User lee = worker("이하늘", store);
        User far = worker("김하늘이", other);
        Long kimAnnual = leave(kim, LeaveType.ANNUAL, 1);
        Long kimSick = leave(kim, LeaveType.SICK, 2);
        Long leeAnnual = leave(lee, LeaveType.ANNUAL, 1);
        Long farAnnual = leave(far, LeaveType.ANNUAL, 1);
        annualLeaveService.processLeave(kimAnnual, admin.getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(LeaveStatus.APPROVED).build());
        em.flush();
        em.clear();

        // 본사: 모든 매장
        assertHq(null, filter(null, null, " 하늘 "), kimAnnual, kimSick, leeAnnual, farAnnual);
        assertHq(null, filter(null, null, "김하늘"), kimAnnual, kimSick, farAnnual);
        assertHq(store.getId(), filter(null, null, "김하늘"), kimAnnual, kimSick);
        assertHq(store.getId(), filter(null, LeaveType.ANNUAL, "김하늘"), kimAnnual);
        assertHq(null, filter(LeaveStatus.PENDING, LeaveType.ANNUAL, "  "), leeAnnual, farAnnual);

        // 점주: 이름이 맞아도 다른 매장 직원은 나오지 않는다
        assertOwner(filter(null, null, "하늘"), kimAnnual, kimSick, leeAnnual);
        assertOwner(filter(null, LeaveType.SICK, null), kimSick);
        assertOwner(filter(LeaveStatus.PENDING, null, "김하늘"), kimSick);
        assertOwner(filter(null, LeaveType.HALF_DAY, "김하늘"));
    }

    /** 한 쪽에 한 건씩 나눠 읽어, 내용과 전체 건수(쪽 번호에 쓰임)가 같은 조건을 쓰는지 함께 본다 */
    private void assertPaged(java.util.function.Function<PageRequest, Page<AnnualLeaveDto.ListItem>> query, Long... ids) {
        assertThat(query.apply(PageRequest.of(0, 10)).getContent())
                .extracting(AnnualLeaveDto.ListItem::getLeaveId).containsExactlyInAnyOrder(ids);
        assertThat(query.apply(PageRequest.of(0, 1)).getTotalElements()).isEqualTo(ids.length);
    }

    private void assertHq(Long storeId, AnnualLeaveService.Filter f, Long... ids) {
        assertPaged(p -> annualLeaveService.getLeaveListForHq(storeId, f, p), ids);
    }

    private void assertOwner(AnnualLeaveService.Filter f, Long... ids) {
        assertPaged(p -> annualLeaveService.getLeaveListByStore(store.getId(), f, p), ids);
    }

    @Test
    @DisplayName("예전 연차 신청(매장 비어 있음)은 시작할 때 직원의 지금 매장으로 채운다")
    void backfillRunner_fillsEmptyStore() throws Exception {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(9, 1), day(9, 1)));
        em.getEntityManager().createQuery("UPDATE AnnualLeave a SET a.store = null WHERE a.id = :id")
                .setParameter("id", leaveId).executeUpdate();
        em.clear();

        new com.jstudy.inout.common.config.LeaveStoreBackfillRunner(em.getEntityManager(), transactionManager).run(null);
        em.clear();

        assertThat(annualLeaveRepository.findById(leaveId).orElseThrow().getStore().getId()).isEqualTo(store.getId());
    }

    @Test
    @DisplayName("연차 처리 실패 - 이미 처리된 신청은 다시 처리할 수 없다")
    void processLeave_fail_alreadyProcessed() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));

        annualLeaveService.processLeave(leaveId, admin.getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(LeaveStatus.APPROVED).build());

        assertThatThrownBy(() -> annualLeaveService.processLeave(leaveId, admin.getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(LeaveStatus.APPROVED).build()))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("이미 처리된 연차 신청입니다.");
    }

    @Test
    @DisplayName("내 연차 신청 상세 조회 실패 - 타인의 신청 조회 시 예외가 발생한다")
    void getMyLeaveDetail_fail_forbidden() {
        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));

        assertThatThrownBy(() -> annualLeaveService.getMyLeaveDetail(admin.getId(), leaveId))
                .isInstanceOf(InoutException.class)
                .hasMessageContaining("본인의 연차 신청만 조회할 수 있습니다.");
    }

    @Test
    @DisplayName("연차 목록 조회 - 상태 필터로 PENDING 건만 조회된다")
    void getLeaveList_filterByStatus() {
        annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(8, 3), day(8, 5)));
        Long approvedId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(10, 3), day(10, 5)));
        annualLeaveService.processLeave(approvedId, admin.getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(LeaveStatus.APPROVED).build());

        Page<AnnualLeaveDto.ListItem> pendingPage =
                annualLeaveService.getLeaveListByStore(store.getId(), filter(LeaveStatus.PENDING, null, null), PageRequest.of(0, 10));

        assertThat(pendingPage.getTotalElements()).isEqualTo(1);
        assertThat(pendingPage.getContent().get(0).getStatus()).isEqualTo(LeaveStatus.PENDING);
    }

    @Test
    @DisplayName("매장 연차 상세 조회 실패 - 타 매장 직원이면 CROSS_STORE_FORBIDDEN")
    void getLeaveDetailByStore_fail_crossStore() {
        // given
        Store otherStore = Store.builder()
                .name("다른매장")
                .address("서울시 마포구")
                .build();
        em.persist(otherStore);

        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(11, 1), day(11, 2)));

        // when & then
        assertThatThrownBy(() -> annualLeaveService.getLeaveDetailByStore(otherStore.getId(), leaveId))
                .isInstanceOf(InoutException.class)
                .satisfies(ex -> assertThat(((InoutException) ex).getResultCode()).isEqualTo("CROSS_STORE_FORBIDDEN"));
    }

    @Test
    @DisplayName("연차 처리 실패 - 처리자에 매장이 없으면 STORE_REQUIRED")
    void processLeave_fail_processorStoreRequired() {
        // given
        User hqAdmin = User.builder()
                .email("hq@test.com")
                .password("pw")
                .name("본사관리자")
                .phone("010-0000-0099")
                .birthday(LocalDate.of(1980, 1, 1))
                .deleted(false)
                .build();
        em.persist(hqAdmin);
        em.flush();

        Long leaveId = annualLeaveService.submitLeave(
                employee.getId(), createRequest(day(12, 1), day(12, 2)));

        // when & then
        assertThatThrownBy(() -> annualLeaveService.processLeave(leaveId, hqAdmin.getId(),
                AnnualLeaveDto.ProcessRequest.builder().status(LeaveStatus.APPROVED).build()))
                .isInstanceOf(InoutException.class)
                .satisfies(ex -> assertThat(((InoutException) ex).getResultCode()).isEqualTo("STORE_REQUIRED"));
    }
}
