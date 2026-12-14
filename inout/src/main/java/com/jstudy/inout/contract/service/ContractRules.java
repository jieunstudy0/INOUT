package com.jstudy.inout.contract.service;

import com.jstudy.inout.contract.dto.ContractTerms;
import com.jstudy.inout.contract.dto.PayAccount;
import com.jstudy.inout.contract.dto.ContractTerms.Shift;
import com.jstudy.inout.contract.entity.WageType;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

/**
 * 근로계약서 내용 검사. 서명을 막는 것(problems)과 알려만 주는 것(warnings)을 나눈다.
 * 사업장 규모나 예외에 따라 달라지는 것은 막지 않고 알려만 준다. 법률 검토를 대신하지 않는다.
 */
public final class ContractRules {

    /** 적용 연도별 최저임금 시급 (고용노동부 고시). 해마다 고시되면 한 줄을 더한다 */
    private static final NavigableMap<Integer, Long> MINIMUM_WAGE = new TreeMap<>(java.util.Map.of(2025, 10_030L, 2026, 10_320L, 2027, 10_700L));
    private static final int MINUTES_4H = 4 * 60;
    /** 직원만 적을 수 있는 항목의 이름 */
    static final String PAY_ACCOUNT = "payAccount";

    private static final int MINUTES_8H = 8 * 60;
    private static final int WEEKLY_HOLIDAY_FROM = 15 * 60;

    private ContractRules() {
    }

    /** field: 화면 입력칸 이름 */
    public record Problem(String field, String message) {
    }

    /** 그 날짜에 적용되는 최저임금. 아직 고시되지 않은 해는 가장 최근 고시액 */
    public static long minimumWage(LocalDate date) {
        var entry = MINIMUM_WAGE.floorEntry(date.getYear());
        return (entry == null ? MINIMUM_WAGE.firstEntry() : entry).getValue();
    }

    public static List<Problem> problems(ContractTerms t, LocalDate birthday) {
        List<Problem> out = new ArrayList<>();
        if (t.startDate() == null) {
            out.add(new Problem("startDate", "근로를 시작하는 날을 입력해 주세요."));
        } else if (t.endDate() != null && t.endDate().isBefore(t.startDate())) {
            out.add(new Problem("endDate", "끝나는 날은 시작하는 날보다 빠를 수 없습니다."));
        }
        requireText(out, "workplace", t.workplace(), "근무장소를 입력해 주세요.");
        requireText(out, "duty", t.duty(), "업무 내용을 입력해 주세요.");
        requireText(out, "workerAddress", t.workerAddress(), "직원의 주소를 입력해 주세요.");
        checkShifts(out, t);
        if (t.weeklyMinutes() >= WEEKLY_HOLIDAY_FROM && t.weeklyHoliday() == null) {
            out.add(new Problem("weeklyHoliday", "한 주에 15시간 이상 일하면 주휴일을 정해야 합니다."));
        }
        if (t.weeklyHoliday() != null && t.shifts().stream().anyMatch(s -> s.day() == t.weeklyHoliday())) {
            out.add(new Problem("weeklyHoliday", "주휴일은 근로일이 아닌 날로 정해 주세요."));
        }
        checkPay(out, t);
        checkAge(out, t, birthday);
        return out;
    }

    private static void requireText(List<Problem> out, String field, String value, String message) {
        if (value == null || value.isBlank()) {
            out.add(new Problem(field, message));
        }
    }

    private static void checkShifts(List<Problem> out, ContractTerms t) {
        if (t.shifts().isEmpty()) {
            out.add(new Problem("shifts", "일하는 요일과 시간을 하나 이상 넣어 주세요."));
            return;
        }
        Set<DayOfWeek> days = new HashSet<>();
        for (Shift s : t.shifts()) {
            if (s.day() == null || s.start() == null || s.end() == null || s.breakMinutes() == null) {
                out.add(new Problem("shifts", "근로일마다 시작·끝나는 시각과 휴게시간을 모두 입력해 주세요."));
                return;
            }
            String day = ContractText.day(s.day()) + "요일";
            if (!days.add(s.day())) {
                out.add(new Problem("shifts", day + "이 두 번 들어 있습니다."));
            } else if (s.start().equals(s.end())) {
                out.add(new Problem("shifts", day + "의 시작과 끝나는 시각이 같습니다."));
            } else if (s.breakMinutes() < 0 || s.workMinutes() <= 0) {
                out.add(new Problem("shifts", day + "의 휴게시간이 근로시간보다 깁니다."));
            } else if (s.workMinutes() >= MINUTES_8H && s.breakMinutes() < 60) {
                out.add(new Problem("shifts", day + "은 8시간 이상 일하므로 휴게시간이 1시간 이상이어야 합니다."));
            } else if (s.workMinutes() >= MINUTES_4H && s.breakMinutes() < 30) {
                out.add(new Problem("shifts", day + "은 4시간 이상 일하므로 휴게시간이 30분 이상이어야 합니다."));
            }
        }
    }

    private static void checkPay(List<Problem> out, ContractTerms t) {
        if (t.wageType() == null || t.wage() == null || t.wage() <= 0) {
            out.add(new Problem("wage", "임금을 입력해 주세요."));
        } else if (t.wageType() == WageType.HOURLY && t.startDate() != null && t.wage() < minimumWage(t.startDate())) {
            out.add(new Problem("wage", t.startDate().getYear() + "년 최저임금(시급 " + ContractText.won(minimumWage(t.startDate())) + ")보다 적습니다."));
        }
        if (t.bonus() != null && t.bonus() < 0) {
            out.add(new Problem("bonus", "상여금은 0원 이상이어야 합니다."));
        }
        if (t.payDay() == null || t.payDay() < 1 || t.payDay() > 31) {
            out.add(new Problem("payDay", "임금을 주는 날을 골라 주세요."));
        }
        checkAccount(out, t.payAccount());
    }

    private static void checkAccount(List<Problem> out, PayAccount a) {
        requireText(out, PAY_ACCOUNT, a.bankName(), "임금을 받을 은행명을 입력해 주세요.");
        requireText(out, PAY_ACCOUNT, a.holder(), "임금을 받을 계좌의 예금주를 입력해 주세요.");
        if (a.number() == null) {
            out.add(new Problem(PAY_ACCOUNT, "임금을 받을 계좌번호를 입력해 주세요."));
        } else if (!a.number().matches("[0-9-]+") || !a.number().replace("-", "").matches("[0-9]{10,16}")) {
            out.add(new Problem(PAY_ACCOUNT, "계좌번호는 숫자 10~16자리로 입력해 주세요. (-는 넣어도 됩니다)"));
        }
    }

    private static void checkAge(List<Problem> out, ContractTerms t, LocalDate birthday) {
        int age = age(t, birthday);
        if (age < 15) {
            out.add(new Problem("startDate", "만 15세 미만은 취직인허증이 필요해 여기서 계약할 수 없습니다."));
        } else if (age < 18) {
            if (t.shifts().stream().anyMatch(s -> s.workMinutes() > 7 * 60)) {
                out.add(new Problem("shifts", "만 18세 미만은 하루 7시간까지 일할 수 있습니다."));
            }
            if (t.weeklyMinutes() > 35 * 60) {
                out.add(new Problem("shifts", "만 18세 미만은 한 주 35시간까지 일할 수 있습니다."));
            }
        }
    }

    /** 일을 시작하는 날의 만 나이. 알 수 없으면 성인으로 본다 */
    private static int age(ContractTerms t, LocalDate birthday) {
        return birthday == null ? 99 : Period.between(birthday, t.startDate() == null ? LocalDate.now() : t.startDate()).getYears();
    }

    public static List<String> warnings(ContractTerms t, LocalDate birthday, String workerName) {
        List<String> out = new ArrayList<>();
        String holder = t.payAccount().holder();
        if (holder != null && !holder.replace(" ", "").equals(workerName.replace(" ", ""))) {
            out.add("예금주(" + holder + ")가 직원 이름(" + workerName + ")과 다릅니다. 임금은 직원 본인의 계좌로 줘야 합니다.");
        }
        if (age(t, birthday) < 18) {
            out.add("만 18세 미만입니다. 친권자 동의서와 가족관계증명서를 매장에 따로 갖춰 두어야 합니다.");
            if (t.shifts().stream().anyMatch(ContractRules::isNight)) {
                out.add("만 18세 미만은 밤 10시부터 아침 6시까지 일하려면 본인 동의와 고용노동부 인가가 필요합니다.");
            }
        }
        if (t.weeklyMinutes() > 52 * 60) {
            out.add("한 주 근로시간이 52시간을 넘습니다. 직원이 5명 이상인 매장은 법에 어긋날 수 있습니다.");
        } else if (t.weeklyMinutes() > 40 * 60) {
            out.add("한 주 근로시간이 40시간을 넘습니다. 직원이 5명 이상인 매장은 넘는 시간에 가산 수당을 줘야 합니다.");
        }
        if (t.weeklyMinutes() >= WEEKLY_HOLIDAY_FROM && t.wageType() == WageType.HOURLY) {
            out.add("한 주 15시간 이상이라 약속한 날에 모두 일하면 주휴수당을 시급과 따로 받습니다.");
        }
        if (!t.accidentInsurance()) {
            out.add("산재보험은 직원이 한 명이어도 들어야 합니다.");
        }
        warnWage(out, t);
        return out;
    }

    private static boolean isNight(Shift s) {
        return s.filled() && (s.start().getHour() >= 22 || s.start().getHour() < 6 || s.end().isBefore(s.start())
                || s.end().isAfter(java.time.LocalTime.of(22, 0)));
    }

    private static void warnWage(List<String> out, ContractTerms t) {
        if (t.startDate() == null || t.wage() == null || t.wageType() == null) {
            return;
        }
        if (t.wageType() == WageType.HOURLY) {
            LocalDate nextYear = LocalDate.of(t.startDate().getYear() + 1, 1, 1);
            long next = minimumWage(nextYear);
            if (t.wage() >= minimumWage(t.startDate()) && t.wage() < next && (t.endDate() == null || !t.endDate().isBefore(nextYear))) {
                out.add(nextYear.getYear() + "년 1월 1일부터는 최저임금이 " + ContractText.won(next) + "이라 그때 시급을 올려야 합니다.");
            }
            return;
        }
        double weekly = t.weeklyMinutes() / 60.0;
        double paid = weekly + (weekly >= 15 ? Math.min(40, weekly) / 40 * 8 : 0);   // 주휴시간 포함
        double monthlyHours = paid * 365 / 7 / 12;
        if (monthlyHours > 0 && t.wage() / monthlyHours < minimumWage(t.startDate())) {
            out.add("월급을 시간으로 나누면 약 " + ContractText.won(Math.round(t.wage() / monthlyHours)) + "으로 최저임금("
                    + ContractText.won(minimumWage(t.startDate())) + ")보다 적을 수 있습니다.");
        }
    }
}
