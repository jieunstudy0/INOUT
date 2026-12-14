import { useState, useEffect, useCallback } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { getChargeDetail, approveChargeRequest, rejectChargeRequest } from '../../../api/adminDepositApi';
import { Toast } from '../../../utils/toast';
import { isStaleDataError } from '../../../utils/resultCodes';
import { dispatchHeaderRefresh } from '../../../utils/headerSync';
import Spinner from '../../../components/common/Spinner';
import AutoGrowTextarea from '../../../components/common/AutoGrowTextarea';
import { ChargeStatusBadge } from '../../../components/deposit/DepositShared';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../../../components/common/ModalFrame';
import BackButton from '../../../components/common/BackButton';

const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;
const formatDateTime = (v) => (v ? new Date(v).toLocaleString('ko-KR') : '-');
/** 금액 빠른 조정 단위 */
const STEPS = [100_000, 500_000, 1_000_000];

/**
 * 최종 확인 창: 승인이면 신청·승인 금액과 처리 뒤 잔액을, 반려면 반려 사유를 한 번 더 보여 주고 [최종 승인]·[최종 반려]를 받는다.
 */
function ConfirmModal({ mode, charge, approvedAmount, adjustReason, rejectReason, balance, busy, onCancel, onConfirm }) {
  const approve = mode === 'approve';
  const adjusted = approve && approvedAmount !== charge.amount;
  const diff = approvedAmount - charge.amount;
  const rows = [
    { label: '가맹점 · 신청자', value: `${charge.storeName} · ${charge.requestUserName}` },
    { label: '신청 금액', value: adjusted ? <span className="text-slate-400 line-through">{won(charge.amount)}</span> : won(charge.amount) },
    approve ? {
      label: '지급할 금액',
      value: <>{won(approvedAmount)}{adjusted && <span className={`ml-1.5 text-xs ${diff > 0 ? 'text-emerald-700' : 'text-rose-700'}`}>({diff > 0 ? '+' : ''}{diff.toLocaleString('ko-KR')}원)</span>}</>,
      strong: true,
    } : null,
    approve && balance != null ? { label: '매장 잔액', value: `${won(balance)} → ${won(balance + approvedAmount)}` } : null,
    adjusted ? { label: '조정 사유', value: adjustReason } : null,
    !approve ? { label: '반려 사유', value: rejectReason, tone: 'danger' } : null,
  ];
  return (
    <ModalFrame
      title={approve ? (adjusted ? '조정 승인 최종 확인' : '충전 승인 최종 확인') : '충전 반려 최종 확인'}
      subtitle={`충전 신청 #${charge.id}`}
      onClose={onCancel} busy={busy}
      footer={(
        <ModalButtons onCancel={onCancel} onConfirm={onConfirm} busy={busy} cancelLabel="돌아가기"
          danger={!approve} confirmLabel={approve ? `${won(approvedAmount)} 최종 승인` : '최종 반려'} />
      )}>
      <ModalSummary rows={rows} />
      <ModalNotes notes={approve
        ? ['확인하면 바로 매장 예치금에 지급되고 되돌릴 수 없습니다.']
        : ['확인하면 반려되고, 사유가 점주에게 전달됩니다.']} />
    </ModalFrame>
  );
}

/**
 * 본사 — 충전 신청 상세 (/admin/deposit/charges/:chargeId).
 * 돈이 걸린 처리라 목록에서 바로 승인·반려하지 않고, 여기서 신청 내용·매장 잔액·최근 신청을 본 뒤
 * 금액을 그대로 또는 조정해 승인하거나 사유를 적어 반려한다. 두 경우 모두 최종 확인 창을 한 번 더 거친다.
 */
export default function DepositChargeDetailAdmPage() {
  const { chargeId } = useParams();
  const navigate = useNavigate();
  const [detail, setDetail] = useState(null);
  const [loading, setLoading] = useState(true);
  const [amountInput, setAmountInput] = useState('');
  const [adjustReason, setAdjustReason] = useState('');
  const [rejectReason, setRejectReason] = useState('');
  const [mode, setMode] = useState(null); // 'approve' | 'reject' — 최종 확인 창
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    setLoading(true);
    getChargeDetail(chargeId)
      .then((d) => {
        setDetail(d);
        setAmountInput(String(d?.charge?.amount ?? ''));
      })
      .catch(() => setDetail(null))
      .finally(() => setLoading(false));
  }, [chargeId]);

  useEffect(() => { load(); }, [load]);

  if (loading) return <div className="py-20 flex justify-center"><Spinner size="lg" /></div>;
  if (!detail) {
    return (
      <div className="py-16 text-center space-y-3">
        <p className="text-slate-600">충전 신청을 찾을 수 없습니다.</p>
        <button type="button" onClick={() => navigate('/admin/deposit/charges')} className="text-sm text-indigo-700 underline">목록으로</button>
      </div>
    );
  }

  const { charge, currentBalance, maxApprovedAmount, recentCharges = [] } = detail;
  const pending = charge.status === 'PENDING';
  const approvedAmount = Number(String(amountInput).replace(/[^0-9]/g, '')) || 0;
  const adjusted = approvedAmount !== charge.amount;
  const amountError = approvedAmount <= 0 ? '1원 이상 입력해 주세요.'
    : maxApprovedAmount && approvedAmount > maxApprovedAmount ? `${won(maxApprovedAmount)} 이하로 입력해 주세요.` : null;

  const bump = (delta) => setAmountInput(String(Math.max(0, approvedAmount + delta)));

  const openApprove = () => {
    if (amountError) return Toast.warning(`지급할 금액을 확인해 주세요. ${amountError}`);
    if (adjusted && adjustReason.trim().length < 2) return Toast.warning('신청 금액과 다르게 승인하려면 조정 사유를 적어 주세요.');
    setMode('approve');
  };
  const openReject = () => {
    if (rejectReason.trim().length < 2) return Toast.warning('반려 사유를 두 글자 이상 적어 주세요.');
    setMode('reject');
  };

  const confirm = async () => {
    setBusy(true);
    try {
      if (mode === 'approve') {
        await approveChargeRequest(charge.id, adjusted
          ? { approvedAmount, adjustReason: adjustReason.trim() }
          : { approvedAmount });
        Toast.success(adjusted ? `${won(approvedAmount)}으로 조정 승인했습니다. 매장 예치금에 지급되었습니다.` : '충전 신청을 승인했습니다. 매장 예치금에 지급되었습니다.');
        dispatchHeaderRefresh({ role: 'ADMIN' });
      } else {
        await rejectChargeRequest(charge.id, rejectReason.trim());
        Toast.success('충전 신청을 반려했습니다. 사유가 점주에게 전달됩니다.');
      }
      navigate('/admin/deposit/charges');
    } catch (err) {
      // 다른 관리자가 먼저 처리했으면 최신 상태를 다시 읽는다
      if (isStaleDataError(err)) { setMode(null); load(); }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-6 max-w-4xl">
      <div className="flex items-center justify-between gap-3 flex-wrap">
        <div>
          <BackButton to="/admin/deposit/charges" />
          <h2 className="mt-2 text-2xl text-slate-900">충전 신청 #{charge.id}</h2>
        </div>
        <ChargeStatusBadge status={charge.status} />
      </div>

      {/* 신청 내용 */}
      <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
        <h3 className="px-5 py-3 border-b border-slate-100 text-sm font-semibold text-slate-700">신청 내용</h3>
        <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-3 px-5 py-4 text-sm">
          <div><dt className="text-xs text-slate-500">가맹점</dt><dd className="text-slate-900 font-semibold">{charge.storeName || '-'}</dd></div>
          <div><dt className="text-xs text-slate-500">신청자</dt><dd className="text-slate-900">{charge.requestUserName || '-'}</dd></div>
          <div><dt className="text-xs text-slate-500">신청 금액</dt><dd className="text-xl font-bold tabular-nums text-slate-900">{won(charge.amount)}</dd></div>
          <div><dt className="text-xs text-slate-500">신청일시</dt><dd className="text-slate-700">{formatDateTime(charge.requestDate)}</dd></div>
          <div className="sm:col-span-2">
            <dt className="text-xs text-slate-500">신청 사유</dt>
            <dd className="mt-0.5 px-3 py-2.5 rounded-xl bg-slate-50 text-slate-800 whitespace-pre-line break-keep">
              {charge.changeRequestId && <span className="inline-block mr-1.5 px-1.5 py-0.5 rounded-[10px] text-[11px] bg-indigo-100 text-indigo-700 align-middle">직원 요청에서 시작</span>}
              {charge.reason || '-'}
            </dd>
          </div>
          {!pending && (
            <div className="sm:col-span-2 text-slate-600">
              {charge.processorName} · {formatDateTime(charge.processDate)}
              {charge.approvedAmount != null && charge.approvedAmount !== charge.amount && <> · 승인 금액 <b>{won(charge.approvedAmount)}</b> (사유: {charge.adjustReason})</>}
              {charge.rejectReason && <> · 반려 사유: {charge.rejectReason}</>}
            </div>
          )}
        </dl>
      </section>

      {/* 판단 자료: 매장 잔액 + 최근 신청 */}
      <section className="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div className="rounded-2xl bg-indigo-50 px-5 py-4">
          <p className="text-sm text-slate-600">매장 예치금 잔액 (지금)</p>
          <p className="mt-1 text-2xl font-semibold tabular-nums text-indigo-700">{currentBalance != null ? won(currentBalance) : '-'}</p>
        </div>
        <div className="md:col-span-2 bg-white rounded-2xl border border-slate-200 overflow-hidden">
          <h3 className="px-4 py-2.5 border-b border-slate-100 text-sm font-semibold text-slate-700">이 매장의 최근 충전 신청</h3>
          {recentCharges.length === 0 ? (
            <p className="px-4 py-3 text-sm text-slate-500">이전 신청이 없습니다.</p>
          ) : (
            <ul className="divide-y divide-slate-100 text-sm">
              {recentCharges.map((r) => (
                <li key={r.id} className="px-4 py-2 flex items-center justify-between gap-3">
                  <span className="text-slate-500 whitespace-nowrap">{r.requestDate ? new Date(r.requestDate).toLocaleDateString('ko-KR') : '-'}</span>
                  <span className="flex-1 truncate text-slate-700" title={r.reason}>{r.reason || '-'}</span>
                  <span className="tabular-nums text-slate-900 whitespace-nowrap">
                    {won(r.approvedAmount ?? r.amount)}
                    {r.approvedAmount != null && r.approvedAmount !== r.amount && <span className="ml-1 text-xs text-slate-400 line-through">{won(r.amount)}</span>}
                  </span>
                  <ChargeStatusBadge status={r.status} />
                </li>
              ))}
            </ul>
          )}
        </div>
      </section>

      {pending && (
        <section className="grid grid-cols-1 md:grid-cols-2 gap-4">
          {/* 승인 (금액 조정 가능) */}
          <div className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
            <h3 className="text-base font-semibold text-slate-900">승인</h3>
            <label className="block">
              <span className="text-xs font-semibold text-slate-600">지급할 금액 (조건부 승인이면 바꿔 주세요)</span>
              <div className="mt-1 flex items-center gap-2">
                <input type="text" inputMode="numeric" value={approvedAmount ? approvedAmount.toLocaleString('ko-KR') : ''}
                  onChange={(e) => setAmountInput(e.target.value.replace(/[^0-9]/g, ''))}
                  aria-label="지급할 금액"
                  className={`flex-1 px-3 py-2.5 text-right text-lg font-semibold tabular-nums border rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 ${amountError ? 'border-rose-300' : 'border-slate-300'}`} />
                <span className="text-slate-600">원</span>
              </div>
            </label>
            <div className="flex flex-wrap gap-1.5">
              {STEPS.map((s) => (
                <span key={s} className="inline-flex">
                  <button type="button" onClick={() => bump(-s)} className="px-2.5 py-1 text-xs rounded-l-full border border-slate-300 text-rose-700 hover:bg-rose-50">−{(s / 10000).toLocaleString()}만</button>
                  <button type="button" onClick={() => bump(s)} className="px-2.5 py-1 text-xs rounded-r-full border border-l-0 border-slate-300 text-emerald-700 hover:bg-emerald-50">+{(s / 10000).toLocaleString()}만</button>
                </span>
              ))}
              {adjusted && (
                <button type="button" onClick={() => setAmountInput(String(charge.amount))} className="px-2.5 py-1 text-xs rounded-full border border-slate-300 text-slate-600 hover:bg-slate-50">신청 금액으로</button>
              )}
            </div>
            {amountError && <p className="text-xs text-rose-600">{amountError}</p>}
            {adjusted && !amountError && (
              <p className="text-sm">
                신청 {won(charge.amount)} → <b className="tabular-nums">{won(approvedAmount)}</b>
                <span className={`ml-1 font-semibold ${approvedAmount > charge.amount ? 'text-emerald-700' : 'text-rose-700'}`}>
                  ({approvedAmount > charge.amount ? '+' : ''}{(approvedAmount - charge.amount).toLocaleString('ko-KR')}원)
                </span>
              </p>
            )}
            {adjusted && (
              <label className="block">
                <span className="text-xs font-semibold text-slate-600">조정 사유 (필수 · 점주에게 보입니다)</span>
                <AutoGrowTextarea minRows={2} maxLength={500} value={adjustReason} onChange={(e) => setAdjustReason(e.target.value)}
                  placeholder="예: 이번 주 입금 확인된 금액만 먼저 반영합니다. 나머지는 입금 확인 후 다시 신청해 주세요."
                  className="w-full mt-1 px-3 py-2.5 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
              </label>
            )}
            <button type="button" onClick={openApprove}
              className="w-full py-3 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700">
              {adjusted ? '조정 승인' : '승인'}
            </button>
          </div>

          {/* 반려 */}
          <div className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
            <h3 className="text-base font-semibold text-slate-900">반려</h3>
            <label className="block">
              <span className="text-xs font-semibold text-slate-600">반려 사유 (필수 · 점주에게 보입니다)</span>
              <AutoGrowTextarea minRows={4} maxLength={255} value={rejectReason} onChange={(e) => setRejectReason(e.target.value)}
                placeholder="예: 입금 확인이 되지 않았습니다. 입금자명을 매장명으로 다시 보내 주세요."
                className="w-full mt-1 px-3 py-2.5 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-rose-400/40" />
            </label>
            <button type="button" onClick={openReject}
              className="w-full py-3 text-sm font-semibold rounded-full border border-rose-300 text-rose-700 hover:bg-rose-50">
              반려
            </button>
          </div>
        </section>
      )}

      {mode && (
        <ConfirmModal mode={mode} charge={charge} approvedAmount={approvedAmount}
          adjustReason={adjustReason.trim()} rejectReason={rejectReason.trim()} balance={currentBalance}
          busy={busy} onCancel={() => setMode(null)} onConfirm={confirm} />
      )}
    </div>
  );
}
