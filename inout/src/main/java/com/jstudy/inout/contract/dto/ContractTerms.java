package com.jstudy.inout.contract.dto;

import com.jstudy.inout.contract.entity.WageType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * 계약 내용 전부. 고용노동부 표준근로계약서(단시간근로자)의 항목을 따랐다.
 * 쓰는 중에는 비어 있을 수 있고, 서명할 때 ContractRules가 검사한다.
 */
public record ContractTerms(
        LocalDate startDate,
        /** 비우면 기간의 정함이 없음 */
        LocalDate endDate,
        @Size(max = 200, message = "근무장소는 200자 이하로 입력해 주세요.") String workplace,
        @Size(max = 200, message = "업무 내용은 200자 이하로 입력해 주세요.") String duty,
        @Size(max = 200, message = "주소는 200자 이하로 입력해 주세요.") String workerAddress,
        @Valid @Size(max = 7, message = "근로일은 7일까지 넣을 수 있습니다.") List<Shift> shifts,
        DayOfWeek weeklyHoliday,
        WageType wageType,
        Long wage,
        Long bonus,
        @Size(max = 200, message = "기타 급여는 200자 이하로 입력해 주세요.") String otherPay,
        /** 매월 며칠. 31은 말일 */
        Integer payDay,
        /** 임금은 언제나 이 계좌로 입금한다 */
        @Valid PayAccount payAccount,
        boolean employmentInsurance,
        boolean accidentInsurance,
        boolean nationalPension,
        boolean healthInsurance,
        @Size(max = 1000, message = "그 밖의 약속은 1000자 이하로 입력해 주세요.") String extraTerms) {

    public record Shift(DayOfWeek day, LocalTime start, LocalTime end, Integer breakMinutes) {

        public boolean filled() {
            return day != null && start != null && end != null && breakMinutes != null;
        }

        /** 시작부터 끝까지의 시간(분). 끝이 시작보다 이르면 다음 날까지 */
        int spanMinutes() {
            int minutes = (int) Duration.between(start, end).toMinutes();
            return minutes <= 0 ? minutes + 24 * 60 : minutes;
        }

        /** 휴게시간을 뺀 근로시간(분) */
        public int workMinutes() {
            return filled() ? Math.max(0, spanMinutes() - breakMinutes) : 0;
        }
    }

    public ContractTerms {
        shifts = shifts == null ? List.of() : List.copyOf(shifts);
        payAccount = payAccount == null ? PayAccount.EMPTY : payAccount;
    }

    public ContractTerms withPayAccount(PayAccount account) {
        return new ContractTerms(startDate, endDate, workplace, duty, workerAddress, shifts, weeklyHoliday, wageType, wage, bonus, otherPay, payDay,
                account, employmentInsurance, accidentInsurance, nationalPension, healthInsurance, extraTerms);
    }

    /** 한 주의 소정근로시간(분) */
    public int weeklyMinutes() {
        return shifts.stream().mapToInt(Shift::workMinutes).sum();
    }
}
