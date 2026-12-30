/** 배송 요청 기한 (날짜만, 'YYYY-MM-DD'). 서버 OrderRequest.checkDueDate와 같은 범위: 내일부터 90일 안 */
const DAY = 24 * 60 * 60 * 1000;
const MAX_DAYS = 90;
const EXPECTED_MAX_DAYS = 30;

const today = () => { const n = new Date(); return new Date(n.getFullYear(), n.getMonth(), n.getDate()); };
const parse = (s) => { const [y, m, d] = s.split('-').map(Number); return new Date(y, m - 1, d); };
const format = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
const after = (days) => { const t = today(); return new Date(t.getFullYear(), t.getMonth(), t.getDate() + days); };

export const dueRange = () => ({ min: format(after(1)), max: format(after(MAX_DAYS)) });

export const isDueDateValid = (s) => { const { min, max } = dueRange(); return !s || (s >= min && s <= max); };

/** 도착 예정일을 고를 수 있는 범위: 오늘부터 30일 안 (서버 Delivery.EXPECTED_DATE_MAX_DAYS). 처음 값은 내일 */
export const expectedRange = () => ({ min: format(today()), max: format(after(EXPECTED_MAX_DAYS)), initial: format(after(1)) });

export const todayText = () => format(today());

export const formatDue = (s) => parse(s).toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short' });

/** 오늘까지 며칠 남았나 (지났으면 음수) */
export const daysLeft = (s) => Math.round((parse(s) - today()) / DAY);
