/**
 * 둥근 탭. 고른 탭은 색을 채우고, 좁은 화면에서는 다음 줄로 넘어간다.
 * tabs: [{ key, label, count }] — count는 0이면 보이지 않는다
 */
export default function PillTabs({ tabs, value, onChange, label, countLabel = '건' }) {
  return (
    <div role="tablist" aria-label={label} className="flex flex-wrap gap-2">
      {tabs.map((t) => {
        const on = t.key === value;
        return (
          <button key={t.key} type="button" role="tab" aria-selected={on} onClick={() => onChange(t.key)}
            className={`inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full border text-sm whitespace-nowrap transition-colors ${
              on ? 'bg-indigo-600 border-indigo-600 text-white font-semibold' : 'bg-white border-slate-300 text-slate-600 hover:bg-slate-50'}`}>
            {t.label}
            {t.count > 0 && (
              <span aria-label={`${countLabel} ${t.count}`}
                className={`min-w-5 px-1.5 rounded-full text-xs font-semibold tabular-nums leading-5 text-center ${
                  on ? 'bg-white text-indigo-700' : 'bg-indigo-50 text-indigo-700'}`}>
                {t.count > 99 ? '99+' : t.count}
              </span>
            )}
          </button>
        );
      })}
    </div>
  );
}
