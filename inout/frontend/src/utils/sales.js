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

/** 들여오는 값(원가). 모르면 0원이 아니라 '원가 없음' */
export const costWon = (n) => (n == null ? '원가 없음' : signedWon(n));

/** 원가 합계. 모르는 품목은 0원으로 더하지 않고 몇 개를 뺐는지 알린다 */
export function costSum(costs) {
  const known = costs.filter((c) => c != null);
  return { cost: known.length ? known.reduce((sum, c) => sum + c, 0) : null, unknown: costs.length - known.length };
}

export const costSumText = ({ cost, unknown }) => (cost == null || unknown === 0 ? costWon(cost) : `${costWon(cost)} (원가 없는 품목 ${unknown}개 빼고)`);

/** 이익률 = 이익 ÷ 원가를 아는 금액. 금액이 0원이면 낼 수 없다 */
export const marginText = (profit, amount) => (profit == null || amount <= 0 ? '-' : `${((profit / amount) * 100).toLocaleString('ko-KR', { maximumFractionDigits: 1 })}%`);
