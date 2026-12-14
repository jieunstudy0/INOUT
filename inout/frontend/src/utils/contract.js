/** 근로계약서 화면이 같이 쓰는 이름·계산·입력값 변환 */

export const CONTRACT_STATUS = {
  DRAFT: { label: '작성 중', cls: 'bg-slate-100 text-slate-600' },
  WAITING_WORKER: { label: '직원 서명 대기', cls: 'bg-amber-100 text-amber-800' },
  WAITING_OWNER: { label: '점주 서명 대기', cls: 'bg-blue-100 text-blue-700' },
  SIGNED: { label: '체결', cls: 'bg-emerald-100 text-emerald-700' },
  REPLACED: { label: '지난 계약', cls: 'bg-slate-100 text-slate-500' },
  CANCELLED: { label: '취소', cls: 'bg-slate-100 text-slate-500' },
};

export const ROLE_LABEL = { WORKER: '직원', OWNER: '점주', HQ: '본사' };

export const DAYS = [
  { key: 'MONDAY', label: '월' }, { key: 'TUESDAY', label: '화' }, { key: 'WEDNESDAY', label: '수' }, { key: 'THURSDAY', label: '목' },
  { key: 'FRIDAY', label: '금' }, { key: 'SATURDAY', label: '토' }, { key: 'SUNDAY', label: '일' },
];
export const dayLabel = (key) => DAYS.find((d) => d.key === key)?.label || '';

export const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;
export const formatDay = (v) => (v ? new Date(`${v}T00:00:00`).toLocaleDateString('ko-KR', { year: 'numeric', month: 'long', day: 'numeric' }) : '');
export const periodText = (start, end) => (start ? `${start.replaceAll('-', '. ')}. ~ ${end ? `${end.replaceAll('-', '. ')}.` : '정하지 않음'}` : '작성 전');
export const wageText = (type, wage) => (wage ? `${type === 'MONTHLY' ? '월급' : '시급'} ${won(wage)}` : '-');

/** 많이 쓰는 은행. 여기에 없으면 직접 적는다 */
export const BANKS = ['국민은행', '신한은행', '우리은행', '하나은행', '농협은행', '기업은행', '카카오뱅크', '토스뱅크', '케이뱅크', 'SC제일은행', 'iM뱅크(대구은행)', '부산은행', '경남은행',
  '광주은행', '전북은행', '제주은행', '수협은행', '새마을금고', '신협', '우체국', '산업은행', '씨티은행'];
export const accountText = (a) => (a?.number ? `${a.bankName} ${a.number} (예금주 ${a.holder})` : '적지 않음');

/** 휴게시간을 뺀 하루 근로시간(분). 끝이 시작보다 이르면 다음 날까지 (서버 ContractTerms.Shift와 같은 계산) */
export function workMinutes({ start, end, breakMinutes }) {
  if (!start || !end) return 0;
  const toMin = (t) => Number(t.slice(0, 2)) * 60 + Number(t.slice(3, 5));
  const span = toMin(end) - toMin(start);
  return Math.max(0, (span <= 0 ? span + 1440 : span) - Number(breakMinutes || 0));
}
export const hoursText = (minutes) => `${Math.floor(minutes / 60)}시간${minutes % 60 ? ` ${minutes % 60}분` : ''}`;

const sortShifts = (shifts) => [...shifts].sort((a, b) => DAYS.findIndex((d) => d.key === a.day) - DAYS.findIndex((d) => d.key === b.day));

/** 서버의 계약 내용 → 입력칸 값 (비어 있는 값은 ''). defaultHolder: 예금주가 비어 있으면 채울 이름 */
export function toForm(t, defaultHolder = '') {
  const s = (v) => (v == null ? '' : String(v));
  return {
    ...t,
    startDate: s(t.startDate), endDate: s(t.endDate), workplace: s(t.workplace), duty: s(t.duty), workerAddress: s(t.workerAddress),
    shifts: sortShifts((t.shifts || []).map((x) => ({ day: x.day, start: s(x.start).slice(0, 5), end: s(x.end).slice(0, 5), breakMinutes: s(x.breakMinutes) }))),
    weeklyHoliday: s(t.weeklyHoliday), wageType: t.wageType || 'HOURLY', wage: s(t.wage), bonus: s(t.bonus), otherPay: s(t.otherPay),
    payDay: s(t.payDay), payAccount: { bankName: s(t.payAccount?.bankName), holder: s(t.payAccount?.holder) || defaultHolder, number: s(t.payAccount?.number) }, extraTerms: s(t.extraTerms),
  };
}

/** 입력칸 값 → 서버로 보낼 계약 내용 */
export function toTerms(f) {
  const text = (v) => v.trim() || null;
  const num = (v) => (v === '' ? null : Number(v));
  return {
    ...f,
    startDate: f.startDate || null, endDate: f.endDate || null, workplace: text(f.workplace), duty: text(f.duty), workerAddress: text(f.workerAddress),
    shifts: f.shifts.map((x) => ({ day: x.day, start: x.start || null, end: x.end || null, breakMinutes: num(x.breakMinutes) })),
    weeklyHoliday: f.weeklyHoliday || null, wage: num(f.wage), bonus: num(f.bonus), otherPay: text(f.otherPay), payDay: num(f.payDay), extraTerms: text(f.extraTerms),
  };
}

/** 요일을 켜고 끈다. 켤 때는 앞에 넣은 날의 시간을 그대로 채워 다시 입력하지 않게 한다 */
export function toggleDay(shifts, day) {
  if (shifts.some((s) => s.day === day)) return shifts.filter((s) => s.day !== day);
  const last = shifts[shifts.length - 1];
  return sortShifts([...shifts, { day, start: last?.start || '09:00', end: last?.end || '15:00', breakMinutes: last?.breakMinutes ?? '30' }]);
}
