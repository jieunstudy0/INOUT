import { HIRE_DATE_MIN, hireDateMax } from '../../utils/hireDate';

/** 입사일 (이메일·소셜 가입 공통). 역할로 '직원'을 골랐을 때만 보여 준다 */
export default function HireDateField({ value, onChange, error, inputClass, labelClass }) {
  return (
    <div>
      <label htmlFor="su-hire" className={labelClass}>입사일 <span className="text-rose-500">*</span></label>
      <input id="su-hire" type="date" name="hireDate" min={HIRE_DATE_MIN} max={hireDateMax()} value={value}
        onChange={(e) => onChange(e.target.value)} className={inputClass} />
      {error
        ? <p role="alert" className="mt-1 ml-1 text-xs text-rose-600">{error}</p>
        : <p className="mt-1 ml-1 text-xs text-slate-500">아직 입사 전이면 입사 예정일을 적어 주세요. 본사가 승인할 때 확인합니다.</p>}
    </div>
  );
}
