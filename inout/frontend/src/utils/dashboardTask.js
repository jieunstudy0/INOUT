export const LOAD_FAILED = '불러오지 못했습니다. 새로고침해 주세요.';

/**
 * 종류별 할 일 하나. base: { key, title, unit, to }, value: 받은 값 (useParts), fill: 값 → { count, sub, to, urgent }
 * 불러오지 못하면 0이 아니라 '-'로 보여 준다 (0은 '할 일이 없다'는 뜻이라).
 */
export function task(base, value, fill) {
  if (value === undefined) return { ...base, loading: true };
  return value === null ? { ...base, count: null, sub: LOAD_FAILED } : { ...base, ...fill(value) };
}
