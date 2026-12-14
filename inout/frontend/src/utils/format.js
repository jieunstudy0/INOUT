/** 숫자와 단위. 값을 받지 못했으면 '0건'이 아니라 '-' (0은 '없다'는 뜻이라 서로 다르다) */
export const withUnit = (value, unit = '') => (value == null ? '-' : `${Number(value).toLocaleString('ko-KR')}${unit}`);

/** 11/30 */
export const shortDate = (v) => { const d = new Date(v); return `${d.getMonth() + 1}/${d.getDate()}`; };

const dayOf = (v) => new Date(v).setHours(0, 0, 0, 0);

/** 그날부터 얼마나 기다렸는지. 시각이 아니라 날짜로 센다: 오늘 / 어제부터 / 4일째 */
export function waitedFor(v) {
  const days = Math.round((dayOf(Date.now()) - dayOf(v)) / 86_400_000);
  if (days <= 0) return '오늘 들어옴';
  return days === 1 ? '어제부터 기다림' : `${days}일째 기다림`;
}

/** 원두 1kg 외 2종 */
export const withOthers = (name, total) => (total > 1 ? `${name} 외 ${total - 1}종` : name);
