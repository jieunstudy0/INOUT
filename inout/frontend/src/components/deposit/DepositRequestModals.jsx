import { useState, useEffect } from 'react';
import { createChangeRequest, cancelChangeRequest } from '../../api/changeRequestApi';
import { DEPOSIT_REQUEST_STATUS } from '../../utils/changeRequest';
import { confirmDialog } from '../../utils/dialog';
import { formatDateTime } from '../../utils/stockCount';
import { Toast } from '../../utils/toast';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../common/ModalFrame';

const QUICK_AMOUNTS = [100_000, 300_000, 500_000, 1_000_000];
const MAX_REQUEST = 100_000_000;
const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;

/**
 * 점주에게 예치금 충전을 요청하는 창.
 * 본사 충전 신청은 점주만 할 수 있어서, 직원은 점주에게 요청을 남기고 점주가 본사에 신청한다.
 */
export function DepositRequestModal({ balance, onClose, onSent }) {
  const [amount, setAmount] = useState('');
  const [reason, setReason] = useState('');
  const [sending, setSending] = useState(false);
  const raw = Number(String(amount).replace(/,/g, '')) || 0;

  useEffect(() => {
    const onKey = (e) => { if (e.key === 'Escape' && !sending) onClose(); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose, sending]);

  const setRaw = (n) => setAmount(n ? Math.min(n, MAX_REQUEST).toLocaleString('ko-KR') : '');

  const send = async () => {
    if (raw <= 0) return Toast.warning('요청할 금액을 입력해 주세요.');
    // 돈이 걸린 요청이라 금액을 한 번 더 확인받는다
    const ok = await confirmDialog(`${won(raw)} 충전을 점주에게 요청할까요?`, {
      title: '충전 요청 확인',
      details: [
        { label: '요청 금액', value: won(raw), strong: true },
        { label: '지금 잔액', value: won(balance) },
        { label: '승인되면 잔액', value: won(Number(balance) + raw) },
        { label: '사유', value: reason.trim() || '(적지 않음)' },
      ],
      notes: ['점주가 확인한 뒤 카드로 바로 충전하거나 본사에 충전을 신청합니다.', '점주가 확인하기 전까지는 [예치금 → 충전 요청]에서 취소할 수 있습니다.'],
      confirmLabel: '이 금액으로 요청',
      cancelLabel: '다시 확인',
    });
    if (!ok) return;
    setSending(true);
    try {
      await createChangeRequest({
        category: 'DEPOSIT_CHARGE',
        amount: raw,
        refType: 'NONE',
        title: `예치금 ${raw.toLocaleString('ko-KR')}원 충전 요청`,
        content: reason.trim() || '발주 결제에 쓸 매장 예치금이 부족합니다.',
      }, null);
      onSent();
    } catch {
      /* 오류 문구는 인터셉터가 보여 준다 */
    } finally {
      setSending(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-end sm:items-center justify-center">
      <div className="absolute inset-0 bg-slate-900/40" onClick={() => !sending && onClose()} />
      <div role="dialog" aria-modal="true" aria-label="점주에게 충전 요청"
        className="relative bg-white w-full sm:max-w-md rounded-t-2xl sm:rounded-2xl shadow-2xl p-6 space-y-4">
        <div>
          <h3 className="text-lg text-slate-900">점주에게 예치금 충전 요청</h3>
          <p className="text-sm text-slate-500 mt-1">점주가 확인한 뒤 카드로 바로 충전하거나 본사에 신청합니다. 처리 결과는 알림으로 알려 드려요.</p>
        </div>

        <div className="flex justify-between text-sm px-4 py-3 rounded-xl bg-slate-50">
          <span className="text-slate-500">지금 잔액</span>
          <span className="font-semibold tabular-nums text-slate-900">{Number(balance).toLocaleString('ko-KR')}원</span>
        </div>

        <div>
          <label htmlFor="deposit-request-amount" className="text-xs font-semibold text-slate-600">요청 금액</label>
          <div className="relative mt-1">
            <input id="deposit-request-amount" type="text" inputMode="numeric" value={amount} autoFocus
              onChange={(e) => setRaw(Number(e.target.value.replace(/[^0-9]/g, '')))}
              placeholder="0"
              className="w-full pl-4 pr-10 py-3 text-right text-lg tabular-nums border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
            <span className="absolute right-4 top-1/2 -translate-y-1/2 text-sm text-slate-500">원</span>
          </div>
          <div className="flex flex-wrap gap-2 mt-2">
            {QUICK_AMOUNTS.map((n) => (
              <button key={n} type="button" onClick={() => setRaw(raw + n)}
                className="px-3 py-1.5 text-xs rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">
                +{n / 10_000}만
              </button>
            ))}
            {raw > 0 && (
              <button type="button" onClick={() => setAmount('')} className="px-3 py-1.5 text-xs text-slate-500 underline underline-offset-2">지우기</button>
            )}
          </div>
        </div>

        <div>
          <label htmlFor="deposit-request-reason" className="text-xs font-semibold text-slate-600">사유 (선택)</label>
          <textarea id="deposit-request-reason" rows={3} maxLength={500} value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="예: 내일 원두 발주에 약 50만 원이 필요합니다."
            className="w-full mt-1 px-3 py-2.5 text-sm border border-slate-300 rounded-xl resize-none focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
        </div>

        <div className="flex gap-2 justify-end">
          <button type="button" onClick={onClose} disabled={sending}
            className="px-5 py-2.5 text-sm rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-50">취소</button>
          <button type="button" onClick={send} disabled={sending || raw <= 0}
            className="px-6 py-2.5 text-sm font-semibold rounded-full bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
            {sending ? '보내는 중...' : '점주에게 요청'}
          </button>
        </div>
      </div>
    </div>
  );
}

/**
 * 충전 요청 상세 — 금액·사유·진행 상태·처리 답변을 보여 준다.
 * 점주가 아직 확인하지 않은 '접수' 상태일 때만 보낸 사람이 [요청 취소]를 할 수 있다 (점주가 본사에 신청하면 '처리 중'이 되어 막힌다).
 */
export function DepositRequestDetailModal({ request: r, onClose, onCancelled, onStale }) {
  const [busy, setBusy] = useState(false);
  const meta = DEPOSIT_REQUEST_STATUS[r.status] || { label: r.statusLabel };
  const cancellable = r.mine && r.status === 'REQUESTED';

  const cancel = async () => {
    const ok = await confirmDialog(`${won(r.amount)} 충전 요청을 취소할까요?`, {
      title: '충전 요청 취소',
      details: [{ label: '요청 금액', value: won(r.amount), strong: true }, { label: '요청 일시', value: formatDateTime(r.createdAt) }],
      notes: ['취소하면 점주에게 취소 알림이 갑니다.', '취소한 요청은 되돌릴 수 없고, 필요하면 새로 요청해야 합니다.'],
      confirmLabel: '요청 취소',
      cancelLabel: '닫기',
      danger: true,
    });
    if (!ok) return;
    setBusy(true);
    try {
      await cancelChangeRequest(r.requestId);
      Toast.success('충전 요청을 취소했습니다.');
      onCancelled();
    } catch {
      // 그사이 점주가 본사에 신청했으면 최신 상태를 다시 불러온다 (문구는 인터셉터가 보여 준다)
      onStale();
      onClose();
    } finally {
      setBusy(false);
    }
  };

  const rows = [
    { label: '요청 금액', value: won(r.amount), strong: true },
    { label: '요청한 사람', value: r.requesterName },
    { label: '진행 상태', value: meta.label },
    { label: '요청 일시', value: formatDateTime(r.createdAt) },
  ];
  if (r.handledAt) rows.push({ label: r.status === 'CANCELLED' ? '취소 일시' : '처리 일시', value: formatDateTime(r.handledAt) });

  return (
    <ModalFrame title="충전 요청 내역" subtitle={r.title} onClose={onClose} busy={busy}
      footer={cancellable
        ? <ModalButtons onCancel={onClose} cancelLabel="닫기" onConfirm={cancel} confirmLabel="요청 취소" danger busy={busy} />
        : <ModalButtons onConfirm={onClose} confirmLabel="닫기" />}>
      <ModalSummary rows={rows} />
      <div>
        <p className="text-xs font-semibold text-slate-600">요청 사유</p>
        <p className="mt-1.5 px-4 py-3 rounded-xl bg-slate-50 text-sm text-slate-800 whitespace-pre-wrap break-keep">{r.content || '-'}</p>
      </div>
      {r.responseMessage && (
        <div>
          <p className="text-xs font-semibold text-slate-600">처리 답변{r.handledByName ? ` · ${r.handledByName}` : ''}</p>
          <p className="mt-1.5 px-4 py-3 rounded-xl bg-indigo-50/60 text-sm text-slate-700 whitespace-pre-wrap break-keep">{r.responseMessage}</p>
        </div>
      )}
      <ModalNotes notes={cancellable
        ? ['점주가 확인하기 전이라 취소할 수 있습니다.']
        : r.status === 'REQUESTED' ? ['점주가 확인하기 전입니다. 취소는 요청한 사람만 할 수 있습니다.']
        : r.status === 'IN_PROGRESS'
          ? ['점주가 이미 본사에 충전을 신청해 취소할 수 없습니다. 필요하면 점주에게 직접 알려 주세요.']
          : ['처리가 끝난 요청입니다.']} />
    </ModalFrame>
  );
}
