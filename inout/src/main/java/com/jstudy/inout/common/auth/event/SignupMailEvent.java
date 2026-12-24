package com.jstudy.inout.common.auth.event;

/**
 * 가입 신청·승인·반려, 이메일 인증번호, 비밀번호 재설정 메일. 업무 트랜잭션 안에서 발행하고, 커밋된 뒤에만 보낸다.
 * (메일 서버가 느리거나 실패해도 업무 처리는 그대로 끝난다)
 */
public record SignupMailEvent(String toEmail, String toName, String title, String contents) {
}
