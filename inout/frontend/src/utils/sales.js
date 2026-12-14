const format = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;

/** offset 0 = 이번 달 1일부터 오늘까지, -1 = 지난달 전체 */
export function monthRange(offset) {
  const n = new Date();
  const first = new Date(n.getFullYear(), n.getMonth() + offset, 1);
  const last = offset === 0 ? n : new Date(n.getFullYear(), n.getMonth() + offset + 1, 0);
  return { from: format(first), to: format(last) };
}

const day = (s) => { const [, m, d] = s.split('-').map(Number); return `${m}월 ${d}일`; };
const year = (s) => `${s.slice(0, 4)}년 `;

/** 12월 1일~12월 13일. 올해가 아니거나 해를 걸치면 연도를 붙인다 */
export function rangeLabel(from, to) {
  const withYear = from.slice(0, 4) !== to.slice(0, 4) || Number(from.slice(0, 4)) !== new Date().getFullYear();
  const a = `${withYear ? year(from) : ''}${day(from)}`;
  if (from === to) return a;
  return `${a}~${from.slice(0, 4) !== to.slice(0, 4) ? year(to) : ''}${day(to)}`;
}

/** 음수는 −4,400원. 0은 부호 없이 */
export const signedWon = (n) => `${n < 0 ? '−' : ''}${Math.abs(n).toLocaleString('ko-KR')}원`;
