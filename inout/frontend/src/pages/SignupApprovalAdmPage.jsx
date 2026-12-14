import { useState, useEffect, useCallback } from 'react';
import { getPendingSignups, approveSignup, rejectSignup, getStores } from '../api/adminUserApi';
import { Toast } from '../utils/toast';
import { isStaleDataError } from '../utils/resultCodes';
import { HIRE_DATE_MIN, hireDateError, hireDateMax } from '../utils/hireDate';
import { confirmDialog } from '../utils/dialog';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import AutoGrowTextarea from '../components/common/AutoGrowTextarea';

const ROLE_OPTIONS = [['EMPLOYEE', '직원'], ['OWNER', '가맹점주']];
const STATUS_OPTIONS = [['ACTIVE', '재직'], ['ON_LEAVE', '휴직']];
const PROVIDER_LABEL = { google: '구글', kakao: '카카오', naver: '네이버' };
const selectCls = 'w-full px-3 py-2 text-sm border border-slate-300 rounded-lg bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30';

/** 가입 신청 한 건: 역할·소속 매장·재직 상태를 골라 승인하거나 사유를 적어 반려한다 */
function SignupCard({ s, stores, busy, onApprove, onReject }) {
  // 가입자가 고른 역할·매장·입사일을 미리 골라 둔다 (본사가 바꿀 수 있고, 승인을 눌러야 정해진다)
  const [role, setRole] = useState(s.requestedRole || 'EMPLOYEE');
  const [storeId, setStoreId] = useState(s.requestedStoreId ? String(s.requestedStoreId) : '');
  const [status, setStatus] = useState('ACTIVE');
  const [hireDate, setHireDate] = useState(s.hireDate || '');
  const [rejecting, setRejecting] = useState(false);
  const [reason, setReason] = useState('');

  return (
    <li className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="text-base font-semibold text-slate-900">{s.name}</p>
          <p className="text-sm text-slate-600">
            {s.email}{s.provider && <span className="ml-2 text-xs text-slate-500">{PROVIDER_LABEL[s.provider] || s.provider} 계정</span>}
          </p>
          <p className="text-xs text-slate-500 mt-0.5">
            {s.phone || '-'} · 생년월일 {s.birthday || '-'} · 신청 {s.requestedAt ? new Date(s.requestedAt).toLocaleString('ko-KR') : '-'}
          </p>
        </div>
        <span className="px-2.5 py-1 text-xs font-semibold rounded-full bg-amber-50 text-amber-700 border border-amber-200">승인 대기 · {s.requestedRole === 'OWNER' ? '가맹점주로' : '직원으로'} 신청</span>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
        <label className="block">
          <span className="text-xs font-semibold text-slate-600">역할</span>
          <select value={role} onChange={(e) => setRole(e.target.value)} className={`${selectCls} mt-1`} aria-label={`${s.name} 역할`}>
            {ROLE_OPTIONS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </label>
        <label className="block">
          <span className="text-xs font-semibold text-slate-600">소속 매장</span>
          <select value={storeId} onChange={(e) => setStoreId(e.target.value)} className={`${selectCls} mt-1 ${storeId ? '' : 'text-slate-400'}`} aria-label={`${s.name} 소속 매장`}>
            <option value="">매장을 고르세요</option>
            {stores.map((st) => <option key={st.id} value={st.id} className="text-slate-900">{st.name}</option>)}
          </select>
          <span className="block mt-1 text-xs text-slate-500">
            {!s.requestedStoreId ? '가입자가 매장을 고르지 않았습니다'
              : storeId === String(s.requestedStoreId) ? '가입자가 고른 매장' : `가입자가 고른 매장: ${s.requestedStoreName}`}
          </span>
        </label>
        <label className="block">
          <span className="text-xs font-semibold text-slate-600">재직 상태</span>
          <select value={status} onChange={(e) => setStatus(e.target.value)} className={`${selectCls} mt-1`} aria-label={`${s.name} 재직 상태`}>
            {STATUS_OPTIONS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
          </select>
        </label>
        {role === 'EMPLOYEE' && (
          <label className="block">
            <span className="text-xs font-semibold text-slate-600">입사일</span>
            <input type="date" min={HIRE_DATE_MIN} max={hireDateMax()} value={hireDate} onChange={(e) => setHireDate(e.target.value)}
              className={`${selectCls} mt-1`} aria-label={`${s.name} 입사일`} />
            <span className="block mt-1 text-xs text-slate-500">{s.hireDate ? `가입자가 적은 날: ${s.hireDate}` : '비워 두면 나중에 점주가 적을 수 있습니다'}</span>
          </label>
        )}
      </div>

      {rejecting ? (
        <div className="space-y-2">
          <AutoGrowTextarea minRows={2} maxLength={255} value={reason} onChange={(e) => setReason(e.target.value)}
            placeholder="반려 사유 (메일로 전달됩니다) 예: 등록된 직원 명단에 없습니다."
            className="w-full px-3 py-2.5 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-rose-400/40" />
          <div className="flex gap-2 justify-end">
            <button type="button" onClick={() => setRejecting(false)} className="px-4 py-2 text-sm rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">취소</button>
            <button type="button" disabled={busy || reason.trim().length < 2} onClick={() => onReject(s, reason.trim())}
              className="px-5 py-2 text-sm font-semibold rounded-full bg-rose-600 text-white hover:bg-rose-700 disabled:opacity-50">
              반려
            </button>
          </div>
        </div>
      ) : (
        <div className="flex gap-2 justify-end">
          <button type="button" onClick={() => setRejecting(true)} disabled={busy}
            className="px-4 py-2 text-sm font-semibold rounded-full border border-rose-300 text-rose-700 hover:bg-rose-50 disabled:opacity-50">
            반려
          </button>
          <button type="button" disabled={busy} onClick={() => {
            if (!storeId) return Toast.warning('소속 매장을 골라 주세요.');
            const hired = role === 'EMPLOYEE' && hireDate ? hireDate : null;
            if (hired && hireDateError(hired)) return Toast.warning(hireDateError(hired));
            onApprove(s, { role, storeId: Number(storeId), status, hireDate: hired });
          }} className="px-5 py-2 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
            {busy ? '처리 중...' : '승인'}
          </button>
        </div>
      )}
    </li>
  );
}

/**
 * 본사 [인사 → 가입 승인] (/admin/signups).
 * 이메일이나 소셜 계정으로 가입한 사람은 승인 전까지 매장도 권한도 없다. 신청한 역할·매장·입사일이 미리 골라져 나오고, 본사가 확인해 승인해야 로그인할 수 있다.
 */
export default function SignupApprovalAdmPage() {
  const [items, setItems] = useState([]);
  const [stores, setStores] = useState([]);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState(null);

  const load = useCallback(() => {
    setLoading(true);
    getPendingSignups()
      .then((data) => setItems(Array.isArray(data) ? data : []))
      .catch(() => setItems([]))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => { load(); }, [load]);
  useEffect(() => { getStores().then((s) => setStores(s || [])).catch(() => {}); }, []);

  const approve = async (s, body) => {
    const storeName = stores.find((st) => st.id === body.storeId)?.name || '';
    const roleLabel = body.role === 'OWNER' ? '가맹점주' : '직원';
    const statusLabel = body.status === 'ACTIVE' ? '재직' : '휴직';
    if (!await confirmDialog(`${s.name}(${s.email}) 님의 가입을 승인할까요?\n\n역할: ${roleLabel}\n소속 매장: ${storeName}\n재직 상태: ${statusLabel}`
      + (body.role === 'EMPLOYEE' ? `\n입사일: ${body.hireDate || '적지 않음'}` : '')
      + (body.status === 'ON_LEAVE' ? '\n\n휴직으로 승인하면 복직 처리 전까지 로그인할 수 없습니다.' : ''), { confirmLabel: '승인', danger: false })) return;
    setBusyId(s.userId);
    try {
      await approveSignup(s.userId, body);
      Toast.success(`${s.name} 님을 ${storeName} ${roleLabel}(으)로 승인했습니다.`);
      load();
    } catch (err) {
      if (isStaleDataError(err) || err?.resultCode === 'ALREADY_PROCESSED') load();
    } finally {
      setBusyId(null);
    }
  };

  const reject = async (s, reason) => {
    if (!await confirmDialog(`${s.name} 님의 가입 신청을 반려할까요?\n가입 신청이 지워지고, 사유가 메일로 전달됩니다.`)) return;
    setBusyId(s.userId);
    try {
      await rejectSignup(s.userId, reason);
      Toast.success('가입 신청을 반려했습니다.');
      load();
    } catch (err) {
      if (isStaleDataError(err) || err?.resultCode === 'ALREADY_PROCESSED') load();
    } finally {
      setBusyId(null);
    }
  };

  return (
    <div className="space-y-5 max-w-4xl">
      <div className="flex items-end justify-between gap-3 flex-wrap">
        <div>
          <h2 className="text-xl font-bold text-slate-800">가입 승인</h2>
          <p className="text-sm text-slate-500 mt-0.5">
            가입자가 고른 역할과 매장, 적은 입사일이 미리 채워져 있습니다. 맞는지 확인하고 승인해야 로그인할 수 있습니다.
          </p>
        </div>
        <button type="button" onClick={load} className="px-4 py-2 text-sm rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">새로고침</button>
      </div>

      {loading ? (
        <div className="py-16 flex justify-center"><Spinner size="lg" /></div>
      ) : items.length === 0 ? (
        <EmptyState message="승인을 기다리는 가입 신청이 없습니다." />
      ) : (
        <ul className="space-y-3">
          {items.map((s) => (
            <SignupCard key={s.userId} s={s} stores={stores} busy={busyId === s.userId} onApprove={approve} onReject={reject} />
          ))}
        </ul>
      )}
    </div>
  );
}
