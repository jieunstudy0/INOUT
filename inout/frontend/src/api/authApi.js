import client, { publicClient, unwrap } from './apiClient';

export function login(email, password) {
  return unwrap(publicClient.post('/user/login', { email, password }));
}

export function logout() {
  return unwrap(client.post('/user/logout'));
}

/** 아이디(이메일) 찾기 — 이름 + 연락처 */
export function findUserId(name, phone) {
  return unwrap(publicClient.post('/user/find', { name, phone }));
}

/** 비밀번호 재설정 메일 요청 */
export function resetPasswordRequest(email, name, phone) {
  return unwrap(publicClient.post('/user/public/password/reset', { email, name, phone }));
}

/** 메일 링크의 resetKey로 새 비밀번호 확정 */
export function resetPasswordComplete(resetKey, newPassword, confirmPassword) {
  return unwrap(
    publicClient.post('/user/resetPassword', { resetKey, newPassword, confirmPassword }),
  );
}

/**
 * 소셜 가입 신청 — 처음 들어온 소셜 사용자(ROLE_GUEST). 본사가 승인해야 로그인할 수 있어 토큰은 오지 않는다.
 * body: { name, role, phone, birthday, storeId, hireDate(직원만), privacyAgreed }
 */
export function completeSocialOnboarding(body) {
  return unwrap(client.post('/auth/social/complete-profile', body));
}

/** 가입 이메일 인증번호 받기 (이미 가입한 이메일이면 DUPLICATE_EMAIL, 60초에 한 번·1시간 5번까지) */
export function sendEmailCode(email) {
  return unwrap(publicClient.post('/user/public/email-code', { email }, { silent: true }));
}

/** 인증번호 확인. 맞으면 { emailToken } — 가입할 때 함께 보낸다 (30분 동안 한 번) */
export function verifyEmailCode(email, code) {
  return unwrap(publicClient.post('/user/public/email-code/verify', { email, code }, { silent: true }));
}

/** 가입 화면의 근무할 매장 목록 [{ id, name, address }] */
export function getSignupStores() {
  return unwrap(publicClient.get('/user/public/stores', { silent: true }));
}

/** 이메일 회원가입 — 승인 대기로 신청된다. 역할·매장은 신청 내용이고 본사가 확정한다. 본사가 승인해야 로그인할 수 있다 */
export function registerUser(body) {
  return unwrap(publicClient.post('/user/register', body, { silent: true }));
}
