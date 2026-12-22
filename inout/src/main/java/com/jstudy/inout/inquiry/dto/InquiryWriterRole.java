package com.jstudy.inout.inquiry.dto;

import com.jstudy.inout.inquiry.entity.Inquiry;

/**
 * 문의 작성자가 점주인지 직원인지 화면 배지용으로 정한다. 목록·상세 응답이 함께 쓴다.
 * 작성자의 역할은 지연 로딩이라 트랜잭션 안에서 불러야 한다 (InquiryService의 조회 메서드는 모두 트랜잭션 안).
 * 예전에는 두 응답에 같은 코드가 있었고 오류를 통째로 삼켜, 역할을 못 읽으면 로그 없이 UNKNOWN이 됐다.
 */
final class InquiryWriterRole {

    static final String OWNER = "OWNER";
    static final String EMPLOYEE = "EMPLOYEE";
    static final String UNKNOWN = "UNKNOWN";

    private InquiryWriterRole() {
    }

    static String of(Inquiry inquiry) {
        if (inquiry.getAuthor() == null || inquiry.getAuthor().getUserRoles() == null) {
            return UNKNOWN;
        }
        boolean isOwner = inquiry.getAuthor().getUserRoles().stream()
                .anyMatch(ur -> ur.getRole() != null && "ROLE_OWNER".equals(ur.getRole().getRoleName()));
        return isOwner ? OWNER : EMPLOYEE;
    }
}
