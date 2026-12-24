package com.jstudy.inout.payment.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.common.auth.entity.Store;
import com.jstudy.inout.common.auth.entity.User;
import com.jstudy.inout.common.config.JpaAuditConfig;
import com.jstudy.inout.order.testsupport.OrderJpaTestApplication;
import com.jstudy.inout.payment.dto.AdminDepositDto;
import com.jstudy.inout.payment.entity.DepositAccount;
import com.jstudy.inout.payment.entity.DepositHistory;
import com.jstudy.inout.payment.entity.TransactionType;
import com.jstudy.inout.payment.service.AdminDepositService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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
import org.springframework.test.context.ContextConfiguration;

/**
 * 본사 거래 이력 조회: 점주(user)가 연결되지 않은 매장 계좌의 내역도 빠지지 않아야 하고,
 * 이번 달 발주 결제 합계는 PAYMENT 내역으로 계산해야 한다 (예전에는 없는 'USE'를 찾아 늘 0이었다).
 */
@DataJpaTest
@ActiveProfiles("jpa-slice")
@ContextConfiguration(classes = OrderJpaTestApplication.class)
@Import(JpaAuditConfig.class)
class DepositHistoryAdminQueryTest {

    @Autowired private DepositHistoryRepository repository;
    @Autowired private DepositAccountRepository accountRepository;
    @Autowired private TestEntityManager em;

    @BeforeEach
    void setUp() {
        Store hapjeong = Store.builder().name("인아웃 합정점").address("서울").build();
        Store seongsu = Store.builder().name("인아웃 성수점").address("서울").build();
        em.persist(hapjeong);
        em.persist(seongsu);
        User owner = User.builder().email("o@test.com").password("pw").name("정하늘")
                .phone("010-1").birthday(LocalDate.of(1980, 1, 1)).store(seongsu).deleted(false).build();
        em.persist(owner);

        // 점주 연결 없이 매장만 있는 계좌 (예전 데모 데이터처럼)
        DepositAccount storeOnly = DepositAccount.builder().store(hapjeong).balance(0L).build();
        DepositAccount withOwner = DepositAccount.builder().user(owner).store(seongsu).balance(0L).build();
        em.persist(storeOnly);
        em.persist(withOwner);

        em.persist(history(storeOnly, TransactionType.CHARGE, 1_000_000L));
        em.persist(history(storeOnly, TransactionType.PAYMENT, 300_000L));
        em.persist(history(withOwner, TransactionType.PAYMENT, 200_000L));
        em.flush();
        em.clear();
    }

    private DepositHistory history(DepositAccount account, TransactionType type, long amount) {
        return DepositHistory.builder().depositAccount(account).type(type).amount(amount)
                .description(type.name()).processedBy(1L).balanceAfter(0L).build();
    }

    @Test
    @DisplayName("점주가 연결되지 않은 매장 계좌의 내역도 전체 조회에 나온다")
    void listsHistoriesOfAccountsWithoutUser() {
        Page<DepositHistory> page = repository.findAdminHistoriesByFilters(null, "", "", PageRequest.of(0, 10));
        assertThat(page.getTotalElements()).isEqualTo(3);
    }

    @Test
    @DisplayName("가맹점 이름(매장명)으로 찾고, 구분으로 거를 수 있다")
    void filtersByStoreNameAndType() {
        assertThat(repository.findAdminHistoriesByFilters(null, "", "합정", PageRequest.of(0, 10)).getTotalElements())
                .isEqualTo(2);
        assertThat(repository.findAdminHistoriesByFilters(null, "PAYMENT", "", PageRequest.of(0, 10)).getTotalElements())
                .isEqualTo(2);
        // 점주 이름으로도 찾을 수 있다
        assertThat(repository.findAdminHistoriesByFilters(null, "", "정하늘", PageRequest.of(0, 10)).getTotalElements())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("이번 달 충전은 카드로 돌려준 충전을 빼고, 카드 취소 실패로 되돌린 돈은 충전으로 세지 않는다")
    void monthlyChargeExcludesCardCancelAndRevert() {
        DepositAccount account = em.getEntityManager()
                .createQuery("select a from DepositAccount a where a.user is null", DepositAccount.class).getSingleResult();
        em.persist(history(account, TransactionType.CARD_CANCEL, 200_000L));          // 카드로 돌려줌
        em.persist(history(account, TransactionType.CARD_CANCEL, 50_000L));           // 카드 취소 시도 (거절됨)
        em.persist(history(account, TransactionType.CARD_CANCEL_REVERT, 50_000L));    // 그래서 되돌림
        em.flush();

        assertThat(summary().getMonthlyCharge()).isEqualTo(1_000_000L - 200_000L);
    }

    @Test
    @DisplayName("이번 달 발주 결제 합계는 PAYMENT 내역을 더한다")
    void monthlyUsageSumsPayments() {
        assertThat(summary().getMonthlyUsage()).isEqualTo(500_000L);
        assertThat(summary().getMonthlyCharge()).isEqualTo(1_000_000L);
    }

    @Test
    @DisplayName("이번 달 합계는 한국 시각으로 1일 0시부터 센다. 1일 새벽 거래도 이번 달이고, 지난달 마지막 순간은 아니다")
    void monthStartsAtKoreanMidnight() {
        LocalDateTime firstDay = LocalDate.now().withDayOfMonth(1).atStartOfDay();
        DepositAccount account = em.getEntityManager()
                .createQuery("select a from DepositAccount a where a.user is null", DepositAccount.class).getSingleResult();
        for (TransactionType type : List.of(TransactionType.CHARGE, TransactionType.PAYMENT)) {
            at(history(account, type, 10L), firstDay);
            at(history(account, type, 200L), firstDay.plusHours(8));
            at(history(account, type, 7L), firstDay.minusSeconds(1));
        }

        assertThat(summary().getMonthlyCharge()).isEqualTo(1_000_000L + 210L);
        assertThat(summary().getMonthlyUsage()).isEqualTo(500_000L + 210L);
    }

    private AdminDepositDto.Summary summary() {
        return new AdminDepositService(repository, accountRepository)
                .getAdminDepositHistory(null, "", "", PageRequest.of(0, 1)).getSummary();
    }

    private void at(DepositHistory history, LocalDateTime at) {
        em.persistAndFlush(history);
        em.getEntityManager().createQuery("UPDATE DepositHistory d SET d.createdAt = :at WHERE d.id = :id")
                .setParameter("at", at).setParameter("id", history.getId()).executeUpdate();
    }
}
