import { useState, useEffect, useCallback } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { getCardCancelDetail, approveCardCancel, rejectCardCancel } from '../../../api/adminDepositApi';
import { Toast } from '../../../utils/toast';
import { isStaleDataError } from '../../../utils/resultCodes';
import Spinner from '../../../components/common/Spinner';
import StepList from '../../../components/common/StepList';
import AutoGrowTextarea from '../../../components/common/AutoGrowTextarea';
import BackButton from '../../../components/common/BackButton';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../../../components/common/ModalFrame';
import { CardCancelStatusBadge } from '../../../components/deposit/DepositShared';

const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;
const formatDateTime = (v) => (v ? new Date(v).toLocaleString('ko-KR') : '-');
const LIST = '/admin/deposit/card-cancels';

/**
 * 취소가 지금 어디까지 왔는지. 끝난 단계엔 언제·얼마였는지, 멈춘 단계엔 왜 멈췄는지를 적는다.
 * 반려·철회·결제사 거절로 끝난 요청은 그 갈래의 단계만 보여 준다.
 */
function buildSteps(d) {
  const c = d.item;
  const steps = [{
    label: '점주 취소 요청',
    done: true,
    at: c.createdAt,
    note: `${c.requesterName} · ${won(c.amount)} 돌려 달라고 요청`,
  }];
  if (c.status === 'REJECTED') {
    steps.push({ label: '본사 반려', done: true, at: c.processedAt, note: `${c.processorName || '본사'} · 사유: ${c.rejectReason}` });
    return steps;
  }
  if (c.status === 'WITHDRAWN') {
    steps.push({ label: '점주가 요청 철회', done: true, at: c.processedAt, note: '돈은 움직이지 않았습니다.' });
    return steps;
  }
  const approved = c.status !== 'REQUESTED';
  steps.push({
    label: '본사 승인 · 예치금 먼저 차감',
    done: approved,
    at: d.cancelApprovedAt || (approved ? c.processedAt : null),
    note: !approved
      ? `승인하면 지금 잔액 ${won(c.currentBalance)}에서 ${won(c.amount)}을 먼저 뺍니다.`
      : d.deducted
        ? `${c.processorName || '본사'} · 예치금 −${won(d.deducted.amount)} → 남은 잔액 ${won(d.deducted.balanceAfter)}`
        : `${c.processorName || '본사'} · 예치금 −${won(c.amount)} (자세한 기록을 남기기 전에 처리된 요청)`,
  });
  const attempts = d.gatewayAttempts
    ? `결제사에 ${d.gatewayAttempts}번 보냄 · 마지막 ${formatDateTime(d.lastAttemptAt)}`
    : '';
  if (c.status === 'FAILED') {
    steps.push({ label: '결제사가 취소 거절', done: true, at: c.processedAt, note: `${attempts} · [${d.failCode}] ${c.failMessage}` });
    steps.push({
      label: '예치금 되돌림',
      done: !!d.reverted,
      at: d.reverted?.at,
      note: d.reverted ? `예치금 +${won(d.reverted.amount)} → 잔액 ${won(d.reverted.balanceAfter)}` : '',
    });
    return steps;
  }
  const done = c.status === 'DONE';
  steps.push({
    label: '결제사에 카드 취소 요청',
    done,
    at: d.lastAttemptAt,
    note: c.status === 'CANCELLING'
      ? `${attempts}${d.lastAttemptError ? ` · 응답 못 받음: ${d.lastAttemptError}` : ''} — [다시 요청]을 눌러 마무리해 주세요.`
      : attempts || (done ? '' : '승인하면 바로 결제사에 보냅니다.'),
  });
  steps.push({
    label: '카드 취소 완료',
    done,
    at: d.canceledAt || (done ? c.processedAt : null),
    note: done ? `${won(c.amount)}을 ${c.cardNumber || '카드'}로 돌려줌${d.transactionKey ? ` · 취소 거래 번호 ${d.transactionKey}` : ''}` : '',
  });
  return steps;
}

/** 최종 확인 창: 승인(또는 다시 요청)이면 돈이 어떻게 움직이는지, 반려면 사유를 한 번 더 보여 준다 */
function ConfirmModal({ mode, detail, rejectReason, busy, onCancel, onConfirm }) {
  const c = detail.item;
  const retry = mode === 'retry';
  const rows = mode === 'reject'
    ? [
      { label: '가맹점 · 요청자', value: `${c.storeName} · ${c.requesterName}` },
      { label: '요청 금액', value: won(c.amount) },
      { label: '반려 사유', value: rejectReason, tone: 'danger' },
    ]
    : [
      { label: '가맹점 · 요청자', value: `${c.storeName} · ${c.requesterName}` },
      { label: '원래 카드 결제', value: `${won(c.chargeAmount)} · ${c.cardNumber || '카드'}` },
      { label: '이미 취소한 금액', value: won(c.chargeCancelledAmount) },
      { label: '이번에 돌려줄 금액', value: won(c.amount), strong: true },
      retry ? null : { label: '매장 예치금', value: `${won(c.currentBalance)} → ${won(Number(c.currentBalance || 0) - Number(c.amount || 0))}` },
    ];
  const notes = mode === 'reject'
    ? ['확인하면 반려되고, 사유가 점주에게 전달됩니다. 돈은 움직이지 않습니다.']
    : retry
      ? ['예치금은 이미 빠졌습니다. 다시 보내도 예치금은 다시 빠지지 않고 카드도 한 번만 취소됩니다.']
      : ['매장 예치금에서 먼저 빼고, 결제한 카드로 돌려줍니다.', '결제사가 취소를 거절하면 뺐던 예치금을 되돌립니다.', '카드 취소는 되돌릴 수 없습니다.'];
  return (
    <ModalFrame
      title={mode === 'reject' ? '취소 요청 반려 최종 확인' : retry ? '카드 취소 다시 요청' : '카드 충전 취소 승인 최종 확인'}
      subtitle={`카드 충전 취소 #${c.id}`}
      onClose={onCancel} busy={busy}
      footer={(
        <ModalButtons onCancel={onCancel} onConfirm={onConfirm} busy={busy} cancelLabel="돌아가기"
          danger={mode === 'reject'}
          confirmLabel={mode === 'reject' ? '최종 반려' : retry ? '다시 요청' : `${won(c.amount)} 취소 승인`} />
      )}>
      <ModalSummary rows={rows} />
      <ModalNotes notes={notes} />
    </ModalFrame>
  );
}

/**
 * 본사 — 카드 충전 취소 상세 (/admin/deposit/card-cancels/:cancelId).
 * 돈이 걸린 처리라 목록에서 바로 승인·반려하지 않고, 여기서 요청 내용·원래 결제·매장 잔액·처리 과정을 본 뒤
 * 승인(예치금 차감 → 카드 일부 취소)하거나 사유를 적어 반려한다. 결제사 응답을 받지 못한 요청은 [다시 요청]으로 마무리한다.
 */
export default function CardCancelDetailAdmPage() {
  const { cancelId } = useParams();
  const navigate = useNavigate();
  const [detail, setDetail] = useState(null);
  const [loading, setLoading] = useState(true);
  const [rejectReason, setRejectReason] = useState('');
  const [mode, setMode] = useState(null); // 'approve' | 'retry' | 'reject'
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    setLoading(true);
    getCardCancelDetail(cancelId)
      .then(setDetail)
      .catch(() => setDetail(null))
      .finally(() => setLoading(false));
  }, [cancelId]);

  useEffect(() => { load(); }, [load]);

  if (loading && !detail) return <div className="py-20 flex justify-center"><Spinner size="lg" /></div>;
  if (!detail) {
    return (
      <div className="py-16 text-center space-y-3">
        <p className="text-slate-600">취소 요청을 찾을 수 없습니다.</p>
        <button type="button" onClick={() => navigate(LIST)} className="text-sm text-indigo-700 underline">목록으로</button>
      </div>
    );
  }

  const c = detail.item;
  const requested = c.status === 'REQUESTED';
  const cancelling = c.status === 'CANCELLING';
  const short = requested && Number(c.currentBalance) < Number(c.amount);
  const others = detail.others || [];
  const closed = ['REJECTED', 'WITHDRAWN', 'FAILED'].includes(c.status);

  const openReject = () => {
    if (rejectReason.trim().length < 2) return Toast.warning('반려 사유를 두 글자 이상 적어 주세요.');
    setMode('reject');
  };

  const confirm = async () => {
    setBusy(true);
    try {
      if (mode === 'reject') {
        await rejectCardCancel(c.id, rejectReason.trim());
        Toast.success('취소 요청을 반려했습니다. 사유가 점주에게 전달됩니다.');
      } else {
        await approveCardCancel(c.id);
        Toast.success(`${c.storeName}에 ${won(c.amount)}을 카드로 돌려줬습니다.`);
      }
    } catch (err) {
      /* 잔액 부족·결제사 거절·응답 없음은 인터셉터가 문구를 보여 준다. 어느 쪽이든 아래에서 지금 상태를 다시 읽는다 */
      if (isStaleDataError(err)) Toast.info('다른 관리자가 먼저 처리했습니다. 지금 상태를 다시 불러옵니다.');
    } finally {
      setBusy(false);
      setMode(null);
      setRejectReason('');
      load();   // 승인·거절·응답 없음 모두 처리 과정이 바뀌므로 이 화면에서 결과를 바로 보여 준다
    }
  };

  return (
    <div className="space-y-6 max-w-5xl">
      <div className="flex items-center justify-between gap-3 flex-wrap">
        <div>
          <BackButton to={LIST} />
          <h2 className="mt-2 text-2xl text-slate-900">카드 충전 취소 #{c.id}</h2>
        </div>
        <CardCancelStatusBadge status={c.status} />
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6 items-start">
        <div className="lg:col-span-2 space-y-6">
          {/* 요청 내용 */}
          <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
            <h3 className="px-5 py-3 border-b border-slate-100 text-sm font-semibold text-slate-700">요청 내용</h3>
            <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-3 px-5 py-4 text-sm">
              <div><dt className="text-xs text-slate-500">가맹점</dt><dd className="text-slate-900 font-semibold">{c.storeName}</dd></div>
              <div><dt className="text-xs text-slate-500">요청자</dt><dd className="text-slate-900">{c.requesterName}</dd></div>
              <div><dt className="text-xs text-slate-500">돌려줄 금액</dt><dd className="text-xl font-bold tabular-nums text-slate-900">{won(c.amount)}</dd></div>
              <div><dt className="text-xs text-slate-500">요청일시</dt><dd className="text-slate-700">{formatDateTime(c.createdAt)}</dd></div>
              <div className="sm:col-span-2">
                <dt className="text-xs text-slate-500">요청 사유</dt>
                <dd className="mt-0.5 px-3 py-2.5 rounded-xl bg-slate-50 text-slate-800 whitespace-pre-line break-keep">{c.reason || '-'}</dd>
              </div>
            </dl>
          </section>

          {/* 원래 카드 결제 */}
          <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
            <div className="px-5 py-3 border-b border-slate-100 flex items-center justify-between gap-3">
              <h3 className="text-sm font-semibold text-slate-700">원래 카드 결제</h3>
              {detail.receiptUrl && (
                <a href={detail.receiptUrl} target="_blank" rel="noopener noreferrer" className="text-xs text-indigo-700 underline">결제 영수증 보기</a>
              )}
            </div>
            <dl className="grid grid-cols-2 sm:grid-cols-4 gap-x-6 gap-y-3 px-5 py-4 text-sm">
              <div><dt className="text-xs text-slate-500">결제 금액</dt><dd className="tabular-nums text-slate-900 font-semibold">{won(c.chargeAmount)}</dd></div>
              <div><dt className="text-xs text-slate-500">이미 취소한 금액</dt><dd className="tabular-nums text-slate-700">{won(c.chargeCancelledAmount)}</dd></div>
              <div><dt className="text-xs text-slate-500">더 취소할 수 있는 금액</dt><dd className="tabular-nums text-slate-700">{won(Number(c.chargeAmount || 0) - Number(c.chargeCancelledAmount || 0))}</dd></div>
              <div><dt className="text-xs text-slate-500">카드 · 결제일시</dt><dd className="text-slate-700">{c.cardNumber || '카드'}<span className="block text-xs text-slate-500">{formatDateTime(c.approvedAt)}</span></dd></div>
              <div className="col-span-2 sm:col-span-4"><dt className="text-xs text-slate-500">주문번호</dt><dd className="text-slate-600 font-mono text-xs break-all">{c.orderId}</dd></div>
            </dl>
          </section>

          {/* 같은 결제의 다른 취소 요청 */}
          <section className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
            <h3 className="px-5 py-3 border-b border-slate-100 text-sm font-semibold text-slate-700">같은 카드 결제의 다른 취소 요청</h3>
            {others.length === 0 ? (
              <p className="px-5 py-3 text-sm text-slate-500">다른 요청이 없습니다.</p>
            ) : (
              <ul className="divide-y divide-slate-100 text-sm">
                {others.map((o) => (
                  <li key={o.id}>
                    <button type="button" onClick={() => navigate(`${LIST}/${o.id}`)}
                      className="w-full px-5 py-2.5 flex items-center gap-3 text-left hover:bg-slate-50">
                      <span className="text-slate-500 whitespace-nowrap">#{o.id} · {o.createdAt ? new Date(o.createdAt).toLocaleDateString('ko-KR') : '-'}</span>
                      <span className="flex-1 truncate text-slate-700" title={o.reason}>{o.reason}</span>
                      <span className="tabular-nums text-slate-900 whitespace-nowrap">{won(o.amount)}</span>
                      <CardCancelStatusBadge status={o.status} />
                    </button>
                  </li>
                ))}
              </ul>
            )}
          </section>
        </div>

        <div className="space-y-6">
          {/* 매장 예치금 */}
          <section className="rounded-2xl bg-indigo-50 px-5 py-4">
            <p className="text-sm text-slate-600">매장 예치금 잔액 (지금)</p>
            <p className="mt-1 text-2xl font-semibold tabular-nums text-indigo-700">{won(c.currentBalance)}</p>
            {requested && (
              <p className={`mt-1 text-sm ${short ? 'font-semibold text-rose-700' : 'text-slate-600'}`}>
                {short ? `잔액이 ${won(c.amount)}보다 적어 승인할 수 없습니다.` : `승인하면 ${won(Number(c.currentBalance) - Number(c.amount))}`}
              </p>
            )}
          </section>

          {/* 처리 과정 */}
          <section className="bg-white rounded-2xl border border-slate-200 px-5 py-4">
            <h3 className="text-sm font-semibold text-slate-700 mb-4">처리 과정</h3>
            <StepList steps={buildSteps(detail)} closed={closed} />
            {detail.receiptUrl && (
              <div className="mt-4 pt-4 border-t border-slate-100">
                <a href={detail.receiptUrl} target="_blank" rel="noopener noreferrer"
                  className="block w-full py-2.5 text-center text-sm font-semibold rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">
                  결제 영수증 보기
                </a>
                {/* 토스는 취소 영수증을 따로 주지 않는다 — 같은 매출전표 링크에서 취소 상태를 확인한다 */}
                <p className="mt-1.5 text-xs text-slate-500 break-keep">카드 매출전표에서 취소 내역도 함께 확인합니다. 결제한 카드 번호로 본인 확인이 필요합니다.</p>
              </div>
            )}
          </section>
        </div>
      </div>

      {requested && (
        <section className="grid grid-cols-1 md:grid-cols-2 gap-4">
          <div className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3 flex flex-col">
            <h3 className="text-base font-semibold text-slate-900">승인</h3>
            <ul className="text-sm text-slate-600 space-y-1 list-disc pl-5 flex-1">
              <li>매장 예치금에서 <b className="tabular-nums">{won(c.amount)}</b>을 먼저 뺍니다.</li>
              <li>그다음 결제사에 카드 결제를 그 금액만큼 취소해 달라고 보냅니다.</li>
              <li>결제사가 거절하면 뺐던 예치금을 되돌립니다.</li>
            </ul>
            <button type="button" onClick={() => setMode('approve')} disabled={short}
              className="w-full py-3 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
              {short ? '잔액 부족 · 승인 불가' : `${won(c.amount)} 취소 승인`}
            </button>
          </div>
          <div className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
            <h3 className="text-base font-semibold text-slate-900">반려</h3>
            <label className="block">
              <span className="text-xs font-semibold text-slate-600">반려 사유 (필수 · 점주에게 보입니다)</span>
              <AutoGrowTextarea minRows={3} maxLength={300} value={rejectReason} onChange={(e) => setRejectReason(e.target.value)}
                placeholder="예: 이미 발주 결제에 쓴 금액입니다. 남은 금액만 다시 요청해 주세요."
                className="w-full mt-1 px-3 py-2.5 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-rose-400/40" />
            </label>
            <button type="button" onClick={openReject}
              className="w-full py-3 text-sm font-semibold rounded-full border border-rose-300 text-rose-700 hover:bg-rose-50">
              반려
            </button>
          </div>
        </section>
      )}

      {cancelling && (
        <section className="bg-white rounded-2xl border border-slate-200 p-5 flex flex-col sm:flex-row sm:items-center gap-3">
          <p className="flex-1 text-sm text-slate-600 break-keep">
            결제사에서 취소 결과를 받지 못했습니다. 예치금은 이미 빠졌으니 [다시 요청]을 눌러 카드 취소를 마무리해 주세요.
            같은 요청이라 카드는 한 번만 취소됩니다.
          </p>
          <button type="button" onClick={() => setMode('retry')}
            className="px-6 py-3 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 whitespace-nowrap">
            다시 요청
          </button>
        </section>
      )}

      {mode && (
        <ConfirmModal mode={mode} detail={detail} rejectReason={rejectReason.trim()}
          busy={busy} onCancel={() => setMode(null)} onConfirm={confirm} />
      )}
    </div>
  );
}
