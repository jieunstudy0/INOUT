import { useId } from 'react';

const MAX = 200;   // 서버 OrderAdmService.MAX_REASON_LENGTH와 같다

/** 반려·대기 사유 입력칸 (필수). 발주 전체 반려 창과 품목 처리 창이 같이 쓴다 */
export default function ReasonField({ label, placeholder, value, onChange, hint }) {
  const id = useId();
  return (
    <div>
      <label htmlFor={id} className="block text-sm font-semibold text-slate-800">
        {label} <span className="text-rose-600">(필수)</span>
      </label>
      <textarea id={id} rows={3} maxLength={MAX} required autoFocus value={value} onChange={(e) => onChange(e.target.value)} placeholder={placeholder}
        className="mt-1.5 w-full rounded-xl border border-slate-300 px-4 py-3 text-sm focus:outline-none focus:border-indigo-600" />
      <p className="mt-1 flex justify-between gap-3 text-xs text-slate-500">
        <span>{value.trim() ? hint : `${label}를 적어야 처리할 수 있습니다.`}</span><span>{value.length}/{MAX}</span>
      </p>
    </div>
  );
}
