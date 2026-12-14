/** 입사일 입력칸의 가장 이른 날·늦은 날. 서버(HireDate)와 같은 규칙: 1950년부터 오늘에서 1년 뒤까지 */
export const HIRE_DATE_MIN = '1950-01-01';

export function hireDateMax() {
  const d = new Date();
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear() + 1}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/** 적지 않았거나 쓸 수 없는 날이면 안내 문구, 괜찮으면 빈 문자열 */
export function hireDateError(value) {
  if (!value) return '입사일을 입력해 주세요.';
  if (value < HIRE_DATE_MIN || value > hireDateMax()) return '입사일을 다시 확인해 주세요. 입사 예정이면 1년 안의 날짜까지 적을 수 있습니다.';
  return '';
}
