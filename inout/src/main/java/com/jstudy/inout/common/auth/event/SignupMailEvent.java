package com.jstudy.inout.common.auth.event;

/**
 * 가입 신청·승인·반려 안내 메일. 업무 트랜잭션 안에서 발행하고, 커밋된 뒤에만 보낸다.
 * (메일 서버가 느리거나 실패해도 가입·승인 처리는 그대로 끝난다)
 */
public record SignupMailEvent(String toEmail, String toName, String title, String contents) {
}
