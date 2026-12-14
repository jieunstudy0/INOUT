import { useEffect, useId } from 'react';

/**
 * 확인 창 공통 틀 — 결제·승인·반려·재고 변경처럼 신중히 눌러야 하는 처리 직전에 띄운다.
 * 모양은 대한항공 안내 창을 참고했다: 어두운 바탕(50%) 위 흰 창, 넉넉한 여백, 오른쪽 위 닫기(×),
 * 큰 제목, 요약 표·점 목록, 아래 둥근 버튼 두 개.
 *
 *   <ModalFrame title="최종 승인 확인" subtitle="발주 #2524" onClose={close}
 *     footer={<ModalButtons onCancel={close} onConfirm={approve} confirmLabel="308,000원 최종 승인" />}>
 *     <ModalSummary rows={[{ label: '결제 금액', value: '308,000원' }]} />
 *     <ModalNotes notes={['승인 뒤에는 되돌릴 수 없습니다.']} />
 *   </ModalFrame>
 *
 * busy가 true면 바탕·× ·Esc로 닫히지 않는다 (처리 중에 창이 사라지지 않게).
 */
/**
 * layer: 'confirm'이면 다른 창 위에 뜨는 확인 창 (DialogHost). 화면의 창(z-110) 안에서 확인 창을 열어도 가려지지 않게 한 단계 위(z-120)에 둔다.
 */
export default function ModalFrame({ title, subtitle, onClose, busy = false, size = 'md', footer, children, layer = 'page' }) {
  const titleId = useId();

  useEffect(() => {
    const onKey = (e) => { if (e.key === 'Escape' && !busy) onClose?.(); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [busy, onClose]);

  const width = size === 'lg' ? 'max-w-[680px]' : size === 'sm' ? 'max-w-[440px]' : 'max-w-[560px]';

  return (
    <div className={`fixed inset-0 ${layer === 'confirm' ? 'z-[120]' : 'z-[110]'} flex items-center justify-center p-4 bg-black/50`}
      onMouseDown={() => { if (!busy) onClose?.(); }}>
      <div role="dialog" aria-modal="true" aria-labelledby={titleId}
        className={`relative w-full ${width} max-h-[90vh] flex flex-col bg-white rounded-2xl shadow-2xl`}
        onMouseDown={(e) => e.stopPropagation()}>
        {onClose && (
          <button type="button" aria-label="닫기" onClick={() => { if (!busy) onClose(); }} disabled={busy}
            className="absolute top-5 right-5 sm:top-6 sm:right-6 p-1 text-indigo-600 hover:text-indigo-800 disabled:opacity-40">
            <svg className="w-6 h-6" fill="none" viewBox="0 0 24 24" strokeWidth="1.8" stroke="currentColor" aria-hidden="true">
              <path strokeLinecap="round" strokeLinejoin="round" d="M6 18L18 6M6 6l12 12" />
            </svg>
          </button>
        )}
        <div className="px-6 sm:px-8 pt-7 sm:pt-8 pb-4 pr-14 sm:pr-16">
          <h3 id={titleId} className="text-2xl font-normal text-indigo-950 break-keep">{title}</h3>
          {subtitle && <p className="mt-1.5 text-sm text-slate-500 break-keep">{subtitle}</p>}
        </div>
        <div className="px-6 sm:px-8 pb-2 overflow-y-auto text-[15px] text-slate-700 leading-relaxed space-y-4">
          {children}
        </div>
        {footer && <div className="px-6 sm:px-8 pt-5 pb-7 sm:pb-8">{footer}</div>}
      </div>
    </div>
  );
}

/** 이름 | 값 요약 줄 (회색 칸). strong: 굵게 강조할 줄(합계 등), tone: 'danger' | 'ok' */
export function ModalSummary({ rows }) {
  const list = (rows || []).filter(Boolean);
  if (list.length === 0) return null;
  return (
    <dl className="rounded-xl bg-slate-50 divide-y divide-slate-200/70">
      {list.map((r, i) => (
        <div key={`${r.label}-${i}`} className="flex items-start justify-between gap-4 px-5 py-3">
          <dt className="text-sm text-slate-600 shrink-0">{r.label}</dt>
          <dd className={`text-right break-keep ${r.strong ? 'text-lg font-bold' : 'text-sm font-semibold'} ${
            r.tone === 'danger' ? 'text-rose-600' : r.tone === 'ok' ? 'text-emerald-700' : 'text-slate-900'}`}>
            {r.value}
          </dd>
        </div>
      ))}
    </dl>
  );
}

/** 점(•) 목록 안내 — 참고 창의 본문처럼 남색 글자. tone: 'danger'면 빨강 */
export function ModalNotes({ notes, tone }) {
  const list = (notes || []).filter(Boolean);
  if (list.length === 0) return null;
  return (
    <ul className={`space-y-1.5 text-sm break-keep ${tone === 'danger' ? 'text-rose-700' : 'text-indigo-900'}`}>
      {list.map((n, i) => (
        <li key={i} className="flex gap-2"><span aria-hidden="true">•</span><span className="whitespace-pre-line">{n}</span></li>
      ))}
    </ul>
  );
}

/** 아래 둥근 버튼 두 개 (취소 | 확정). danger면 확정 버튼이 빨강 */
export function ModalButtons({ onCancel, onConfirm, confirmLabel = '확인', cancelLabel = '취소', danger = false, busy = false, disabled = false, confirmRef }) {
  return (
    <div className={`grid gap-3 ${onCancel ? 'grid-cols-2' : 'grid-cols-1'}`}>
      {onCancel && (
        <button type="button" onClick={onCancel} disabled={busy}
          className="h-12 rounded-full border border-indigo-600 bg-white text-sm font-semibold text-indigo-600 hover:bg-indigo-50 disabled:opacity-50">
          {cancelLabel}
        </button>
      )}
      <button ref={confirmRef} type="button" onClick={onConfirm} disabled={busy || disabled}
        className={`h-12 rounded-full text-sm font-semibold text-white disabled:opacity-40 ${
          danger ? 'bg-rose-600 hover:bg-rose-700' : 'bg-indigo-600 hover:bg-indigo-700'}`}>
        {busy ? '처리 중…' : confirmLabel}
      </button>
    </div>
  );
}
