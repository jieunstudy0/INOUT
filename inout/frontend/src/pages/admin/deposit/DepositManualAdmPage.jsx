import { useState, useEffect, useCallback } from 'react';
import { adminChargeDeposit, getFranchiseeUserList, getAdminDepositList } from '../../../api/adminDepositApi';
import { Toast } from '../../../utils/toast';
import { confirmDialog } from '../../../utils/dialog';
import { dispatchHeaderRefresh } from '../../../utils/headerSync';
import Spinner from '../../../components/common/Spinner';
import { DepositPageHeader, SignedAmount } from '../../../components/deposit/DepositShared';

const QUICK = [100_000, 500_000, 1_000_000, 5_000_000];
const EMPTY = { targetUserId: '', amount: '', description: '본사 수동 지급' };

/** 본사 — 수동 지급. 충전 신청 없이 본사가 가맹점 예치금에 직접 넣는다 (프로모션 지원금·정산 보정 등). */
export default function DepositManualAdmPage() {
  const [franchisees, setFranchisees] = useState([]);
  const [loadingUsers, setLoadingUsers] = useState(true);
  const [form, setForm] = useState(EMPTY);
  const [submitting, setSubmitting] = useState(false);
  const [recent, setRecent] = useState([]);

  const loadRecent = useCallback(() => {
    getAdminDepositList({ page: 0, size: 8, type: 'CHARGE', keyword: '' })
      .then((data) => setRecent(data.histories?.content || []))
      .catch(() => {});
  }, []);

  useEffect(() => {
    getFranchiseeUserList()
      .then((users) => setFranchisees(users || []))
      .catch(() => {})
      .finally(() => setLoadingUsers(false));
    loadRecent();
  }, [loadRecent]);

  const raw = Number(String(form.amount).replace(/,/g, '')) || 0;
  const target = franchisees.find((u) => String(u.userId) === String(form.targetUserId));
  const setAmount = (n) => setForm((f) => ({ ...f, amount: n ? n.toLocaleString('ko-KR') : '' }));

  const submit = async (e) => {
    e.preventDefault();
    if (!target || raw <= 0) {
      Toast.warning('대상 가맹점과 지급 금액을 입력해 주세요.');
      return;
    }
    if (!form.description.trim()) {
      Toast.warning('지급 사유를 입력해 주세요. 가맹점 거래 내역에 그대로 보입니다.');
      return;
    }
    const ok = await confirmDialog(
      `${target.storeName}에 ${raw.toLocaleString('ko-KR')}원을 지급할까요?\n\n사유: ${form.description.trim()}`,
      { confirmLabel: '지급', danger: false });
    if (!ok) return;
    setSubmitting(true);
    try {
      await adminChargeDeposit({ targetUserId: Number(form.targetUserId), amount: raw, description: form.description.trim() });
      Toast.success('수동 지급이 완료되었습니다.');
      setForm(EMPTY);
      loadRecent();
      dispatchHeaderRefresh({ role: 'ADMIN' });
    } catch {
      /* interceptor */
    } finally {
      setSubmitting(false);
    }
  };

  const inputCls = 'w-full px-4 py-2.5 text-sm border border-slate-300 rounded-[10px] bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/40';

  return (
    <div className="space-y-6">
      <DepositPageHeader title="수동 지급"
        description="충전 신청 없이 본사가 가맹점 예치금에 직접 넣습니다. 프로모션 지원금·정산 보정 등에 씁니다." />

      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] gap-6">
        <form onSubmit={submit} className="bg-white rounded-2xl border border-slate-200 p-6 space-y-5">
          <div>
            <label htmlFor="manual-target" className="block text-sm font-semibold text-slate-700 mb-1.5">대상 가맹점</label>
            {loadingUsers ? (
              <div className={`${inputCls} flex items-center gap-2 text-slate-400`}><Spinner size="sm" /> 가맹점 목록을 불러오는 중...</div>
            ) : (
              <select id="manual-target" value={form.targetUserId}
                onChange={(e) => setForm({ ...form, targetUserId: e.target.value })} className={inputCls}>
                <option value="" disabled>가맹점을 선택해 주세요</option>
                {franchisees.map((u) => (
                  <option key={u.userId} value={u.userId}>{u.storeName} · {u.userName} 점주</option>
                ))}
              </select>
            )}
          </div>

          <div>
            <label htmlFor="manual-amount" className="block text-sm font-semibold text-slate-700 mb-1.5">지급 금액</label>
            <div className="relative">
              <input id="manual-amount" type="text" inputMode="numeric" value={form.amount} placeholder="0"
                onChange={(e) => setAmount(Number(e.target.value.replace(/[^0-9]/g, '')))}
                className={`${inputCls} pr-10 text-right text-lg tabular-nums`} />
              <span className="absolute right-4 top-1/2 -translate-y-1/2 text-sm text-slate-500">원</span>
            </div>
            <div className="flex flex-wrap gap-2 mt-2">
              {QUICK.map((n) => (
                <button key={n} type="button" onClick={() => setAmount(raw + n)}
                  className="px-3 py-1.5 text-xs rounded-full border border-indigo-200 text-indigo-700 hover:bg-indigo-50">
                  +{n / 10_000}만
                </button>
              ))}
              {raw > 0 && (
                <button type="button" onClick={() => setAmount(0)} className="px-2 py-1.5 text-xs text-slate-500 underline underline-offset-2">지우기</button>
              )}
            </div>
          </div>

          <div>
            <label htmlFor="manual-desc" className="block text-sm font-semibold text-slate-700 mb-1.5">지급 사유 (가맹점 거래 내역에 보입니다)</label>
            <input id="manual-desc" type="text" maxLength={100} value={form.description}
              onChange={(e) => setForm({ ...form, description: e.target.value })}
              placeholder="예: 신메뉴 출시 프로모션 지원금" className={inputCls} />
          </div>

          <button type="submit" disabled={submitting || !form.targetUserId || raw <= 0}
            className="w-full py-3 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
            {submitting ? '지급하는 중...' : raw > 0 && target ? `${target.storeName}에 ${raw.toLocaleString('ko-KR')}원 지급` : '지급하기'}
          </button>
        </form>

        <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden self-start">
          <div className="px-6 py-4 border-b border-slate-100">
            <h3 className="text-base text-slate-900">최근 충전·지급 내역</h3>
            <p className="text-xs text-slate-500 mt-0.5">충전 승인과 수동 지급이 함께 보입니다.</p>
          </div>
          {recent.length === 0 ? (
            <p className="px-6 py-8 text-sm text-center text-slate-400">내역이 없습니다.</p>
          ) : (
            <ul className="divide-y divide-slate-100">
              {recent.map((h) => (
                <li key={h.id} className="px-6 py-3 flex items-center justify-between gap-3">
                  <div className="min-w-0">
                    <p className="text-sm text-slate-800 truncate">{h.storeName} · {h.description}</p>
                    <p className="text-xs text-slate-500 mt-0.5">{new Date(h.createdAt).toLocaleString('ko-KR')}</p>
                  </div>
                  <SignedAmount type={h.type} amount={h.amount} />
                </li>
              ))}
            </ul>
          )}
        </section>
      </div>
    </div>
  );
}
