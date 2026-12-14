/** 밑줄 탭 — 상단 대표 메뉴와 같은 모양. 휴대폰에서는 폭을 나눠 모두 한 줄에 보이고 건수는 아래에 둔다. tabs: [{ key, label, count }] */
export default function LineTabs({ label, tabs, value, onChange }) {
  return (
    <div role="tablist" aria-label={label} className="flex border-b border-slate-200">
      {tabs.map((t) => {
        const isActive = value === t.key;
        return (
          <button key={t.key} type="button" role="tab" aria-selected={isActive} onClick={() => onChange(t.key)}
            className={`relative flex-1 sm:flex-none px-1 sm:px-4 py-3 text-xs sm:text-[15px] break-keep transition-colors ${isActive ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900'}`}>
            {t.label} <span className="block sm:inline text-sm tabular-nums text-slate-500">{t.count}</span>
            <span className={`absolute left-1 right-1 sm:left-4 sm:right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${isActive ? 'opacity-100' : 'opacity-0'}`} />
          </button>
        );
      })}
    </div>
  );
}
