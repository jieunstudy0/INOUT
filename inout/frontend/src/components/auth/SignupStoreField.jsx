import { useEffect, useState } from 'react';
import { getSignupStores } from '../../api/authApi';

export const UNDECIDED = 'none';

/** 근무할 매장 (이메일·소셜 가입 공통). onChange(값, 매장 이름) — 값은 매장 id 문자열 또는 UNDECIDED */
export default function SignupStoreField({ value, onChange, error, inputClass, labelClass }) {
  const [stores, setStores] = useState([]);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    getSignupStores().then((list) => setStores(list || [])).catch(() => setFailed(true));
  }, []);

  const picked = stores.find((s) => String(s.id) === value);
  return (
    <div>
      <label htmlFor="su-store" className={labelClass}>근무할 매장 <span className="text-rose-500">*</span></label>
      <select id="su-store" name="storeId" value={value} className={`${inputClass} ${value ? '' : 'text-slate-400'}`}
        onChange={(e) => onChange(e.target.value, stores.find((s) => String(s.id) === e.target.value)?.name || '아직 정해지지 않음')}>
        <option value="" disabled>매장을 고르세요</option>
        {stores.map((s) => <option key={s.id} value={s.id} className="text-slate-900">{s.name}</option>)}
        <option value={UNDECIDED} className="text-slate-900">아직 정해지지 않았어요</option>
      </select>
      {picked && <p className="mt-1 ml-1 text-xs text-slate-500">{picked.address}</p>}
      {value === UNDECIDED && <p className="mt-1 ml-1 text-xs text-slate-500">본사가 승인할 때 매장을 정합니다.</p>}
      {failed && <p className="mt-1 ml-1 text-xs text-amber-700">매장 목록을 불러오지 못했습니다. 새로고침하거나 &quot;아직 정해지지 않았어요&quot;를 골라 주세요.</p>}
      {error && <p role="alert" className="mt-1 ml-1 text-xs text-rose-600">{error}</p>}
    </div>
  );
}
