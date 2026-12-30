package com.jstudy.inout.leave.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.common.exception.InoutException;
import com.jstudy.inout.leave.dto.AnnualLeaveDto;
import com.jstudy.inout.leave.dto.LeaveDraftResponse;
import com.jstudy.inout.leave.entity.AnnualLeave;
import com.jstudy.inout.leave.entity.LeaveStatus;
import com.jstudy.inout.leave.entity.LeaveType;
import com.jstudy.inout.leave.repository.AnnualLeaveRepository;
import com.jstudy.inout.notification.entity.NotificationType;
import com.jstudy.inout.notification.service.Notifier;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("jpa-slice")
@Import({JpaAuditConfig.class, AnnualLeaveService.class, LeaveDraftService.class})
class LeaveDraftServiceTest {

    private static final LocalDate DAY = LocalDate.now().plusDays(10);

    @Autowired
    private TestEntityManager em;
    @Autowired
    private AnnualLeaveRepository annualLeaveRepository;
    @Autowired
    private AnnualLeaveService annualLeaveService;
    @Autowired
    private LeaveDraftService service;
    @MockBean
    private Notifier notifier;

    private Store store;
    private Long me;
    private Long coworker;

    @BeforeEach
    void setUp() {
        store = em.persist(Store.builder().name("테스트매장").address("서울").build());
        me = user("me@test.com");
        coworker = user("coworker@test.com");
    }

    private Long user(String email) {
        return em.persistAndFlush(User.builder().email(email).password("pw").name("직원").phone("010-0000-0001")
                .birthday(LocalDate.of(1995, 1, 1)).store(store).deleted(false).build()).getId();
    }

    private static AnnualLeaveDto.CreateRequest form(LocalDate start, LocalDate end, LeaveType type, String reason) {
        return AnnualLeaveDto.CreateRequest.builder().startDate(start).endDate(end).type(type).reason(reason).build();
    }

    private Long saveDraft() {
        return service.save(me, form(DAY, DAY, LeaveType.ANNUAL, "병원"));
    }

    @Test
    @DisplayName("임시저장은 신청이 아니다 - 점주에게 보이지도 알리지도 않고, 그 날짜로 다른 신청을 막지도 않는다")
    void savingIsNotRequesting() {
        saveDraft();

        assertThat(annualLeaveService.getLeaveListByStore(store.getId(), new AnnualLeaveService.Filter(null, null, null), PageRequest.of(0, 10))).isEmpty();
        assertThat(annualLeaveRepository.count()).isZero();
        verifyNoInteractions(notifier);
        assertThat(annualLeaveService.submitLeave(me, form(DAY, DAY, LeaveType.ANNUAL, null))).isNotNull();
    }

    @Test
    @DisplayName("저장한 신청서를 고쳐서 신청하면 고친 내용으로 신청되고, 점주에게 알리고, 임시저장은 없어진다. 다시 신청할 수 없다")
    void submitsSavedForm() {
        Long draftId = saveDraft();
        service.update(me, draftId, form(DAY, DAY.plusDays(1), LeaveType.SICK, "입원"));
        em.flush();
        em.clear();
        assertThat(service.getMyDrafts(me)).singleElement()
                .extracting(LeaveDraftResponse::endDate, LeaveDraftResponse::type, LeaveDraftResponse::reason)
                .containsExactly(DAY.plusDays(1), LeaveType.SICK, "입원");

        AnnualLeave leave = annualLeaveRepository.findById(service.submit(me, draftId)).orElseThrow();

        assertThat(leave.getStatus()).isEqualTo(LeaveStatus.PENDING);
        assertThat(leave.getEndDate()).isEqualTo(DAY.plusDays(1));
        assertThat(leave.getType()).isEqualTo(LeaveType.SICK);
        assertThat(leave.getReason()).isEqualTo("입원");
        verify(notifier).send(eq(NotificationType.LEAVE_REQUESTED), any(), any(), eq(me), any());
        assertThat(service.getMyDrafts(me)).isEmpty();
        assertThatThrownBy(() -> service.submit(me, draftId)).isInstanceOf(InoutException.class).hasMessageContaining("이미 신청했거나");
        assertThat(annualLeaveRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("이미 신청한 날짜와 겹쳐 신청이 안 되면 임시저장은 남는다")
    void keepsDraftWhenSubmitFails() {
        Long draftId = saveDraft();
        annualLeaveService.submitLeave(me, form(DAY, DAY, LeaveType.ANNUAL, null));

        assertThatThrownBy(() -> service.submit(me, draftId)).isInstanceOf(InoutException.class).hasMessageContaining("겹칩니다");
        assertThat(service.getMyDrafts(me)).hasSize(1);
    }

    @Test
    @DisplayName("저장해 둔 사이 날짜가 지나면 신청되지 않고 임시저장은 남는다")
    void keepsDraftWhenDatePassed() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        Long draftId = service.save(me, form(yesterday, yesterday, LeaveType.ANNUAL, null));

        assertThatThrownBy(() -> service.submit(me, draftId)).isInstanceOf(InoutException.class).hasMessageContaining("병가만");
        assertThat(service.getMyDrafts(me)).hasSize(1);
        assertThat(annualLeaveRepository.count()).isZero();
    }

    @Test
    @DisplayName("남의 임시저장은 보거나 고치거나 지우거나 신청할 수 없다")
    void othersCannotTouch() {
        Long draftId = saveDraft();

        assertThat(service.getMyDrafts(coworker)).isEmpty();
        assertThatThrownBy(() -> service.getMyDraft(coworker, draftId)).isInstanceOf(InoutException.class);
        assertThatThrownBy(() -> service.update(coworker, draftId, form(DAY, DAY, LeaveType.SICK, null))).isInstanceOf(InoutException.class);
        assertThatThrownBy(() -> service.delete(coworker, draftId)).isInstanceOf(InoutException.class);
        assertThatThrownBy(() -> service.submit(coworker, draftId)).isInstanceOf(InoutException.class);
        assertThat(service.getMyDraft(me, draftId).type()).isEqualTo(LeaveType.ANNUAL);
        assertThat(annualLeaveRepository.count()).isZero();
    }

    @Test
    @DisplayName("시작일이 종료일보다 늦으면 저장하지 않고, 20건이 넘으면 지우라고 알린다. 지우면 다시 저장된다")
    void limits() {
        assertThatThrownBy(() -> service.save(me, form(DAY, DAY.minusDays(1), LeaveType.ANNUAL, null))).hasMessageContaining("시작일은");
        Long last = null;
        for (int i = 0; i < LeaveDraftService.MAX_DRAFTS; i++) {
            last = saveDraft();
        }
        assertThatThrownBy(this::saveDraft).isInstanceOf(InoutException.class).hasMessageContaining("20건");
        service.delete(me, last);
        assertThat(saveDraft()).isNotNull();
    }
}
