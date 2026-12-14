import { formatDateTime } from '../../utils/stockCount';

/**
 * 위에서 아래로 가는 진행 단계 (배송 상세·입고 요청 상세 오른쪽). steps: { label, done, at, note }
 * 처음으로 끝나지 않은 단계가 "지금 단계"다. closed면 멈춘 것이라 지금 단계를 표시하지 않는다.
 */
export default function StepList({ steps, closed = false }) {
  const current = closed ? -1 : steps.findIndex((s) => !s.done);
  return (
    <ol>
      {steps.map((s, i) => {
        const now = i === current;
        return (
          <li key={s.label} aria-current={now ? 'step' : undefined} className="relative flex gap-3 pb-5 last:pb-0">
            {i < steps.length - 1 && <span className={`absolute left-[11px] top-6 bottom-0 w-0.5 ${s.done ? 'bg-indigo-600' : 'bg-slate-200'}`} />}
            <span className={`relative shrink-0 w-6 h-6 rounded-full flex items-center justify-center text-xs font-semibold ${
              s.done ? 'bg-indigo-600 text-white' : now ? 'bg-white text-indigo-700 border-2 border-indigo-600' : 'bg-slate-100 text-slate-400'}`}>
              {s.done ? '✓' : i + 1}
            </span>
            <div className="min-w-0 pt-0.5">
              <p className={`text-sm ${s.done || now ? 'font-semibold text-slate-900' : 'text-slate-400'}`}>
                {s.label}{now && <span className="ml-2 text-xs font-semibold text-indigo-700">지금 단계</span>}
              </p>
              {s.done && s.at && <p className="text-xs text-slate-500 mt-0.5">{formatDateTime(s.at)}</p>}
              {s.note && (s.done || now) && <p className="text-xs text-slate-500 mt-0.5">{s.note}</p>}
            </div>
          </li>
        );
      })}
    </ol>
  );
}
