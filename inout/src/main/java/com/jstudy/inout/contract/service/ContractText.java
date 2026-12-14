package com.jstudy.inout.contract.service;

import com.jstudy.inout.contract.dto.ContractTerms;
import com.jstudy.inout.contract.dto.ContractTerms.Shift;
import com.jstudy.inout.contract.entity.WageType;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 계약 내용을 사람이 읽는 글로 바꾸고, 무엇이 바뀌었는지 "시급: 10,320원 → 11,000원"처럼 적는다 */
final class ContractText {

    private static final String NONE = "없음";
    private static final String ACCOUNT_NUMBER = "임금 계좌번호";

    private ContractText() {
    }

    static String won(long amount) {
        return String.format("%,d원", amount);
    }

    static String day(DayOfWeek day) {
        return "월화수목금토일".substring(day.getValue() - 1, day.getValue());
    }

    /** 바뀐 항목만. 순서는 계약서의 순서를 따른다 */
    static List<String> changes(ContractTerms before, ContractTerms after) {
        Map<String, String> old = describe(before);
        List<String> out = new ArrayList<>();
        describe(after).forEach((name, value) -> {
            if (!value.equals(old.get(name))) {
                // 기록에는 계좌번호를 그대로 남기지 않는다. 비교는 전체 번호로 한다
                out.add(name.equals(ACCOUNT_NUMBER)
                        ? name + ": " + text(before.payAccount().maskedNumber()) + " → " + text(after.payAccount().maskedNumber())
                        : name + ": " + old.get(name) + " → " + value);
            }
        });
        return out;
    }

    private static Map<String, String> describe(ContractTerms t) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("시작하는 날", text(t.startDate()));
        m.put("끝나는 날", t.endDate() == null ? "정하지 않음" : t.endDate().toString());
        m.put("근무장소", text(t.workplace()));
        m.put("업무 내용", text(t.duty()));
        m.put("직원 주소", text(t.workerAddress()));
        m.put("근로일과 시간", shifts(t));
        m.put("주휴일", t.weeklyHoliday() == null ? NONE : day(t.weeklyHoliday()) + "요일");
        m.put("임금", t.wage() == null ? NONE : (t.wageType() == WageType.MONTHLY ? "월급 " : "시급 ") + won(t.wage()));
        m.put("상여금", t.bonus() == null || t.bonus() == 0 ? NONE : won(t.bonus()));
        m.put("기타 급여", text(t.otherPay()));
        m.put("임금을 주는 날", t.payDay() == null ? NONE : t.payDay() == 31 ? "매월 말일" : "매월 " + t.payDay() + "일");
        m.put("임금 계좌 은행", text(t.payAccount().bankName()));
        m.put("임금 계좌 예금주", text(t.payAccount().holder()));
        m.put(ACCOUNT_NUMBER, text(t.payAccount().number()));
        m.put("사회보험", insurances(t));
        m.put("그 밖의 약속", text(t.extraTerms()));
        return m;
    }

    private static String text(Object value) {
        return value == null || value.toString().isBlank() ? NONE : value.toString().trim();
    }

    private static String shifts(ContractTerms t) {
        String joined = t.shifts().stream()
                .sorted(Comparator.comparing(Shift::day, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(s -> s.filled() ? day(s.day()) + " " + s.start() + "~" + s.end() + "(휴게 " + s.breakMinutes() + "분)" : "쓰는 중")
                .collect(Collectors.joining(", "));
        return joined.isEmpty() ? NONE : joined;
    }

    private static String insurances(ContractTerms t) {
        List<String> names = new ArrayList<>();
        if (t.employmentInsurance()) names.add("고용");
        if (t.accidentInsurance()) names.add("산재");
        if (t.nationalPension()) names.add("국민연금");
        if (t.healthInsurance()) names.add("건강");
        return names.isEmpty() ? NONE : String.join("·", names);
    }
}
