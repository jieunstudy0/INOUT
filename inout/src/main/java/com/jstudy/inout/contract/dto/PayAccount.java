package com.jstudy.inout.contract.dto;

import jakarta.validation.constraints.Size;

/** 임금을 받을 직원의 계좌. 직원만 적고 고친다 */
public record PayAccount(
        @Size(max = 30, message = "은행명은 30자 이하로 입력해 주세요.") String bankName,
        @Size(max = 50, message = "예금주는 50자 이하로 입력해 주세요.") String holder,
        @Size(max = 30, message = "계좌번호는 30자 이하로 입력해 주세요.") String number) {

    public static final PayAccount EMPTY = new PayAccount(null, null, null);

    public PayAccount {
        bankName = trim(bankName);
        holder = trim(holder);
        number = trim(number);
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** 뒤 네 자리만 보이는 계좌번호 */
    public String maskedNumber() {
        return number == null ? null : "****" + number.substring(Math.max(0, number.length() - 4));
    }

    /** 실수로 로그에 찍혀도 계좌번호가 남지 않게 한다 */
    @Override
    public String toString() {
        return "PayAccount[" + bankName + ", " + maskedNumber() + "]";
    }
}
