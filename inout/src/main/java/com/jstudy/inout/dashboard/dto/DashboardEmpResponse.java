package com.jstudy.inout.dashboard.dto;

import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 직원 대시보드 맨 위 줄과 상단 메뉴가 함께 쓰는 값. 할 일·재고·배송은 화면이 각 목록에서 직접 읽는다 */
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class DashboardEmpResponse {

    private String userName;
    private String storeName;
    private long depositBalance;
    /** 잔여 연차 일수 (기본 부여 − 승인 사용분). 반차는 0.5일 */
    private double remainingLeaveDays;
    private int grantedLeaveDays;
    /** 입사일이 등록되지 않았으면 null */
    private Employment employment;
    private int cartItemCount;

    /**
     * 입사일과 재직 기간.
     * @param days 입사일을 1일째로 센 재직일. 아직 입사 전이면 0 이하 (입사 전날이 0)
     * @param years 꽉 채운 햇수, @param months 그 나머지 달수
     */
    public record Employment(LocalDate hireDate, long days, int years, int months) {

        public static Employment of(LocalDate hireDate, LocalDate today) {
            if (hireDate == null) {
                return null;
            }
            Period period = hireDate.isAfter(today) ? Period.ZERO : Period.between(hireDate, today);
            return new Employment(hireDate, ChronoUnit.DAYS.between(hireDate, today) + 1, period.getYears(), period.getMonths());
        }
    }
}
