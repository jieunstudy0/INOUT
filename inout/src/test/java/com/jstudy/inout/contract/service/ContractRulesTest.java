package com.jstudy.inout.contract.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.jstudy.inout.contract.dto.ContractTerms;
import com.jstudy.inout.contract.dto.ContractTerms.Shift;
import com.jstudy.inout.contract.dto.PayAccount;
import com.jstudy.inout.contract.entity.WageType;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 근로계약서 내용 검사: 서명을 막는 것과 알려만 주는 것 */
class ContractRulesTest {

    private static final LocalDate ADULT = LocalDate.of(2000, 1, 1);
    private static final LocalDate START = LocalDate.of(2026, 12, 7);

    static final PayAccount ACCOUNT = new PayAccount("국민은행", "홍길동", "123456-01-234567");

    @Test
    @DisplayName("빠짐없이 쓴 계약서는 고칠 것이 없다")
    void complete() {
        assertThat(ContractRules.problems(terms(START, 10_320L, DayOfWeek.SUNDAY, shift(DayOfWeek.MONDAY, 9, 18, 60)), ADULT)).isEmpty();
    }

    @Test
    @DisplayName("비어 있는 계약서는 꼭 필요한 항목을 모두 알려 준다")
    void empty() {
        ContractTerms blank = new ContractTerms(null, null, " ", null, null, null, null, null, null, null, null, null, null, false, false, false, false, null);
        assertThat(fields(blank, ADULT)).containsExactly("startDate", "workplace", "duty", "workerAddress", "shifts", "wage", "payDay", "payAccount", "payAccount", "payAccount");
    }

    @Test
    @DisplayName("최저임금은 일을 시작하는 해의 시급과 비교한다. 기간이 다음 해로 이어지면 오를 시급을 알려 준다")
    void minimumWage() {
        Shift day = shift(DayOfWeek.MONDAY, 9, 13, 30);
        assertThat(fields(terms(START, 10_319L, null, day), ADULT)).containsExactly("wage");
        assertThat(fields(terms(START, 10_320L, null, day), ADULT)).isEmpty();
        assertThat(fields(terms(LocalDate.of(2027, 1, 1), 10_320L, null, day), ADULT)).containsExactly("wage");
        assertThat(ContractRules.warnings(terms(START, 10_320L, null, day), ADULT, "홍길동")).anyMatch(w -> w.contains("10,700원"));
        assertThat(ContractRules.warnings(terms(START, 10_700L, null, day), ADULT, "홍길동")).noneMatch(w -> w.contains("최저임금"));
        assertThat(ContractRules.minimumWage(LocalDate.of(2031, 1, 1))).as("아직 고시되지 않은 해는 가장 최근 고시액").isEqualTo(10_700L);
    }

    @Test
    @DisplayName("휴게시간: 4시간 일하면 30분, 8시간 일하면 1시간. 밤을 넘겨 일해도 같은 기준으로 센다")
    void breaks() {
        assertThat(fields(terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 13, 0)), ADULT)).containsExactly("shifts");
        assertThat(fields(terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 12, 0)), ADULT)).isEmpty();
        assertThat(fields(terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 18, 30)), ADULT)).containsExactly("shifts");
        Shift overnight = shift(DayOfWeek.FRIDAY, 22, 6, 60);
        assertThat(overnight.workMinutes()).isEqualTo(7 * 60);
        assertThat(fields(terms(START, 11_000L, null, overnight), ADULT)).isEmpty();
        assertThat(fields(terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 9, 0)), ADULT)).contains("shifts");
        assertThat(fields(terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 10, 90)), ADULT)).containsExactly("shifts");
    }

    @Test
    @DisplayName("한 주 15시간부터 주휴일이 필요하고, 주휴일은 일하는 날일 수 없다. 같은 요일을 두 번 넣을 수 없다")
    void weeklyHoliday() {
        Shift[] fifteen = {shift(DayOfWeek.MONDAY, 9, 17, 30), shift(DayOfWeek.TUESDAY, 9, 17, 30)};   // 7시간 30분 × 2
        assertThat(fields(terms(START, 11_000L, null, fifteen), ADULT)).containsExactly("weeklyHoliday");
        assertThat(fields(terms(START, 11_000L, DayOfWeek.MONDAY, fifteen), ADULT)).containsExactly("weeklyHoliday");
        assertThat(fields(terms(START, 11_000L, DayOfWeek.SUNDAY, fifteen), ADULT)).isEmpty();
        assertThat(fields(terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 12, 0), shift(DayOfWeek.MONDAY, 13, 16, 0)), ADULT)).containsExactly("shifts");
    }

    @Test
    @DisplayName("만 18세 미만은 하루 7시간·한 주 35시간까지, 만 15세 미만은 쓸 수 없다. 나이는 일을 시작하는 날로 센다")
    void minors() {
        Shift eight = shift(DayOfWeek.MONDAY, 9, 18, 60);
        assertThat(fields(terms(START, 11_000L, null, eight), START.minusYears(18))).isEmpty();
        assertThat(fields(terms(START, 11_000L, null, eight), START.minusYears(18).plusDays(1))).containsExactly("shifts");
        ContractTerms shortDay = terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 12, 0));
        assertThat(fields(shortDay, START.minusYears(16))).isEmpty();
        assertThat(ContractRules.warnings(shortDay, START.minusYears(16), "홍길동")).anyMatch(w -> w.contains("친권자"));
        assertThat(fields(shortDay, START.minusYears(15).plusDays(1))).containsExactly("startDate");
    }

    @Test
    @DisplayName("월급은 주휴시간을 더한 시간으로 나눠 최저임금보다 적을 수 있다고 알려만 준다")
    void monthlyWage() {
        Shift[] full = {shift(DayOfWeek.MONDAY, 9, 18, 60), shift(DayOfWeek.TUESDAY, 9, 18, 60), shift(DayOfWeek.WEDNESDAY, 9, 18, 60),
                shift(DayOfWeek.THURSDAY, 9, 18, 60), shift(DayOfWeek.FRIDAY, 9, 18, 60)};
        ContractTerms low = monthly(2_000_000L, full);
        assertThat(ContractRules.problems(low, ADULT)).isEmpty();
        assertThat(ContractRules.warnings(low, ADULT, "홍길동")).anyMatch(w -> w.contains("최저임금"));
        assertThat(ContractRules.warnings(monthly(2_156_880L, full), ADULT, "홍길동")).as("2026년 월 환산액(209시간)").noneMatch(w -> w.contains("최저임금"));
    }

    @Test
    @DisplayName("끝나는 날은 시작하는 날보다 빠를 수 없다")
    void period() {
        ContractTerms t = terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 12, 0));
        assertThat(fields(withEnd(t, START.minusDays(1)), ADULT)).containsExactly("endDate");
        assertThat(fields(withEnd(t, START), ADULT)).isEmpty();
    }

    @Test
    @DisplayName("임금 계좌: 은행명·예금주·계좌번호가 모두 있어야 하고 번호는 숫자 10~16자리. 예금주가 직원과 다르면 알려 준다")
    void payAccount() {
        ContractTerms t = terms(START, 11_000L, null, shift(DayOfWeek.MONDAY, 9, 12, 0));
        assertThat(fields(t.withPayAccount(null), ADULT)).containsExactly("payAccount", "payAccount", "payAccount");
        for (String ok : List.of("1234567890", "1234567890123456", "123-456789-01")) {
            assertThat(fields(t.withPayAccount(new PayAccount("신한은행", "홍길동", ok)), ADULT)).as(ok).isEmpty();
        }
        for (String bad : List.of("123456789", "12345678901234567", "1234567890a", "----------", "1234 567890")) {
            assertThat(fields(t.withPayAccount(new PayAccount("신한은행", "홍길동", bad)), ADULT)).as(bad).containsExactly("payAccount");
        }
        assertThat(ContractRules.warnings(t, ADULT, "홍 길동")).noneMatch(w -> w.contains("예금주"));
        assertThat(ContractRules.warnings(t, ADULT, "임꺽정")).anyMatch(w -> w.contains("예금주"));
    }

    private static List<String> fields(ContractTerms t, LocalDate birthday) {
        return ContractRules.problems(t, birthday).stream().map(ContractRules.Problem::field).toList();
    }

    static Shift shift(DayOfWeek day, int from, int to, int rest) {
        return new Shift(day, LocalTime.of(from, 0), LocalTime.of(to, 0), rest);
    }

    static ContractTerms terms(LocalDate start, Long wage, DayOfWeek holiday, Shift... shifts) {
        return new ContractTerms(start, null, "합정점", "음료 제조", "서울 마포구", List.of(shifts), holiday, WageType.HOURLY, wage,
                null, null, 10, ACCOUNT, true, true, true, true, null);
    }

    private static ContractTerms monthly(Long wage, Shift... shifts) {
        ContractTerms t = terms(START, wage, DayOfWeek.SUNDAY, shifts);
        return new ContractTerms(t.startDate(), t.endDate(), t.workplace(), t.duty(), t.workerAddress(), t.shifts(), t.weeklyHoliday(), WageType.MONTHLY,
                t.wage(), null, null, 10, ACCOUNT, true, true, true, true, null);
    }

    private static ContractTerms withEnd(ContractTerms t, LocalDate end) {
        return new ContractTerms(t.startDate(), end, t.workplace(), t.duty(), t.workerAddress(), t.shifts(), t.weeklyHoliday(), t.wageType(),
                t.wage(), null, null, 10, ACCOUNT, true, true, true, true, null);
    }
}
