const field = 'border border-slate-300 rounded-lg bg-white text-sm focus:outline-none focus:border-indigo-600';

/** 수량 −/+ 칸 (0 ~ max). value는 글자다 */
export default function QtyInput({ value, max, label, onChange }) {
  return (
    <span className="inline-flex items-center gap-1.5 shrink-0">
      <button type="button" aria-label={`${label} 1개 줄이기`} disabled={Number(value) <= 0} onClick={() => onChange(String(Number(value) - 1))}
        className="w-9 h-9 rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-40">−</button>
      <input type="number" inputMode="numeric" min="0" max={max} value={value} aria-label={label} onChange={(e) => onChange(e.target.value)}
        className={`${field} w-14 h-9 px-1 text-center tabular-nums`} />
      <button type="button" aria-label={`${label} 1개 늘리기`} disabled={Number(value) >= max} onClick={() => onChange(String(Number(value) + 1))}
        className="w-9 h-9 rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-40">+</button>
    </span>
  );
}
