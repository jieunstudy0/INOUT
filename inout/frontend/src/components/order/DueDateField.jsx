import { useId } from 'react';
import { dueRange, isDueDateValid } from '../../utils/dueDate';

/** 배송 요청 기한 입력 (선택). 직원의 발주 신청 창과 점주의 승인 요청이 같이 쓴다. value: 'YYYY-MM-DD' 또는 '' */
export default function DueDateField({ value, onChange }) {
  const id = useId();
  const { min, max } = dueRange();
  const bad = !isDueDateValid(value);
  return (
    <div>
      <label htmlFor={id} className="block text-sm font-semibold text-slate-800">배송 요청 기한 <span className="font-normal text-slate-500">(선택)</span></label>
      <div className="mt-1.5 flex items-center gap-2">
        <input id={id} type="date" min={min} max={max} value={value} onChange={(e) => onChange(e.target.value)} aria-invalid={bad}
          className={`flex-1 min-w-0 h-11 rounded-xl border bg-white px-4 text-sm text-slate-900 focus:outline-none focus:border-indigo-600 ${bad ? 'border-rose-400' : 'border-slate-300'}`} />
        {value && <button type="button" onClick={() => onChange('')} className="shrink-0 h-11 px-3 text-sm text-slate-600 hover:text-slate-900">지우기</button>}
      </div>
      <p className={`mt-1 text-xs ${bad ? 'text-rose-600' : 'text-slate-500'}`}>
        {bad ? '기한은 내일부터 90일 안의 날짜로 정해 주세요. 지난 날짜면 다시 고르거나 지워 주세요.' : '이 날까지 꼭 받아야 할 때만 정해 주세요. 본사에 보내는 요청이며, 보장된 날짜는 아닙니다.'}
      </p>
    </div>
  );
}
