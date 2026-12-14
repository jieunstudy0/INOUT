import { withUnit } from '../../utils/format';

/**
 * 월별 금액 막대 (만원). months: [{ month: '2026-12', totalAmount }] 오래된 달부터.
 * 이번 달은 아직 끝나지 않아 진한 색으로 구분한다. 환불이 더 많아 음수인 달은 막대 없이 숫자만 붉게 보인다
 */
export default function MonthChart({ months }) {
  const max = Math.max(...months.map((m) => m.totalAmount), 1);
  return (
    <ul className="grid grid-cols-6 gap-2 h-44">
      {months.map((m, i) => (
        <li key={m.month} title={`${m.month} ${withUnit(m.totalAmount, '원')}`} className="flex flex-col justify-end items-center min-w-0 text-xs text-slate-500">
          <span className={`tabular-nums ${m.totalAmount < 0 ? 'text-rose-600' : 'text-slate-700'}`}>
            {(m.totalAmount / 10_000).toLocaleString('ko-KR', { maximumFractionDigits: Math.abs(m.totalAmount) < 10_000 ? 1 : 0 })}
          </span>
          <span className={`my-1 w-full max-w-11 rounded-t ${i === months.length - 1 ? 'bg-indigo-600' : 'bg-indigo-300'}`}
            style={{ height: `${(Math.max(m.totalAmount, 0) / max) * 7.5}rem` }} />
          {Number(m.month.slice(5))}월
        </li>
      ))}
    </ul>
  );
}
