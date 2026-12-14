/** 새 비밀번호 규칙 (서버 NewPassword와 같은 규칙). 가입·직원 등록·내 정보·재설정이 함께 쓴다 */
export const PASSWORD_HINT = '8~64자, 영문·숫자·특수문자';

/** 규칙에 맞으면 '', 아니면 안내 문구 */
export function passwordError(password) {
  return /^[\x21-\x7E]{8,64}$/.test(password) ? '' : '비밀번호는 8~64자의 영문·숫자·특수문자로 입력해 주세요. (공백·한글 불가)';
}
