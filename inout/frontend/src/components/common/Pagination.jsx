const SHOWN = 5;

/** 목록 아래 쪽 번호 (발주 관리·배송 관리). page는 0부터. 번호는 지금 쪽을 가운데 두고 5개까지 보여 준다 */
export default function Pagination({ page, totalPages, onPageChange }) {
  if (totalPages <= 1) return null;
  const start = Math.max(0, Math.min(page - 2, totalPages - SHOWN));
  const pages = Array.from({ length: Math.min(SHOWN, totalPages) }, (_, i) => start + i);
  const base = 'w-9 h-9 flex items-center justify-center rounded-lg text-sm font-medium transition-colors';
  const arrow = (label, to, disabled, d) => (
    <button type="button" aria-label={label} disabled={disabled} onClick={() => onPageChange(to)}
      className={`${base} ${disabled ? 'text-slate-300 cursor-not-allowed' : 'text-slate-500 hover:bg-slate-100'}`}>
      <svg className="w-4 h-4" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor" aria-hidden="true"><path strokeLinecap="round" strokeLinejoin="round" d={d} /></svg>
    </button>
  );

  return (
    <nav aria-label="목록 페이지" className="flex items-center justify-center gap-1">
      {arrow('이전 페이지', page - 1, page === 0, 'M15.75 19.5L8.25 12l7.5-7.5')}
      {pages.map((p) => (
        <button key={p} type="button" aria-label={`${p + 1}페이지`} aria-current={p === page ? 'page' : undefined} onClick={() => onPageChange(p)}
          className={`${base} ${p === page ? 'bg-indigo-600 text-white' : 'text-slate-600 hover:bg-slate-100'}`}>{p + 1}</button>
      ))}
      {arrow('다음 페이지', page + 1, page >= totalPages - 1, 'M8.25 4.5l7.5 7.5-7.5 7.5')}
    </nav>
  );
}
