import { useState } from 'react';
import { modifyAndApproveOwnerOrder, rejectOwnerDraft } from '../../api/orderOwnerApi';
import { confirmDialog } from '../../utils/dialog';
import { formatDue, isDueDateValid } from '../../utils/dueDate';
import { isStaleDataError } from '../../utils/resultCodes';
import { Toast } from '../../utils/toast';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';
import DueDateField from './DueDateField';
import ReasonField from './ReasonField';

const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;

/**
 * 점주가 직원 기안에서 하는 일: 배송 요청 기한을 정하고 [본사에 승인 요청](예치금 결제), 또는 사유를 적어 [기안 반려].
 * lines: 수량을 고치고 뺀 것을 제외한 품목. onChanged: 처리했거나 누가 먼저 처리했을 때 상세를 다시 불러온다.
 */
export default function OwnerDraftActions({ orderId, employeeName, initialDueDate, lines, total, onChanged }) {
  const [dueDate, setDueDate] = useState(initialDueDate || '');
  const [busy, setBusy] = useState(false);
  const [rejecting, setRejecting] = useState(false);
  const [reason, setReason] = useState('');

  const run = async (action, message) => {
    setBusy(true);
    try {
      await action();
      Toast.success(message);
      setRejecting(false);
      onChanged();
    } catch (err) {
      // 다른 사람이 먼저 처리한 기안이면 최신 상태를 다시 불러온다 (잔액 부족은 토스트의 충전 버튼으로 안내)
      if (isStaleDataError(err)) { setRejecting(false); onChanged(); }
    } finally {
      setBusy(false);
    }
  };

  // 매장 예치금이 빠지는 결제라 무엇을 얼마에 언제까지 받는지 보여 주고 한 번 더 확인한다
  const request = async () => {
    const ok = await confirmDialog('이대로 결제하고 본사에 승인을 요청할까요?', {
      title: '본사 승인 요청',
      subtitle: `발주 #${orderId}${employeeName ? ` · ${employeeName}` : ''}`,
      details: [
        ...lines.map((l) => ({ label: l.itemName, value: `${l.quantity.toLocaleString()}개 · ${won(l.priceSnapshot * l.quantity)}` })),
        { label: '배송 요청 기한', value: dueDate ? `${formatDue(dueDate)}까지` : '없음' },
        { label: '결제 금액 (매장 예치금)', value: won(total), strong: true },
      ],
      notes: ['결제하면 매장 예치금에서 바로 빠지고, 본사 승인 대기로 넘어갑니다.', '본사가 반려하면 반려한 만큼 예치금이 환불됩니다.'],
      confirmLabel: `${won(total)} 결제하고 요청`,
      danger: false,
    });
    if (!ok) return;
    run(() => modifyAndApproveOwnerOrder(orderId, { items: lines.map((l) => ({ itemId: l.itemId, quantity: l.quantity })), deliveryDueDate: dueDate || null }),
      '본사에 승인을 요청했습니다.');
  };

  return (
    <div className="space-y-4">
      <DueDateField value={dueDate} onChange={setDueDate} />
      <div className="grid grid-cols-[1fr_1.6fr] gap-3">
        <button type="button" onClick={() => { setReason(''); setRejecting(true); }} disabled={busy}
          className="h-12 rounded-full border border-rose-300 bg-white text-sm font-semibold text-rose-700 hover:bg-rose-50 disabled:opacity-50">
          기안 반려
        </button>
        <button type="button" onClick={request} disabled={busy || lines.length === 0 || !isDueDateValid(dueDate)}
          className="h-12 rounded-full bg-indigo-600 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-40">
          본사에 승인 요청
        </button>
      </div>
      <p className="text-xs text-slate-500">{lines.length === 0 ? '모든 품목을 뺐습니다. 보내지 않으려면 기안을 반려해 주세요.' : `승인을 요청하면 매장 예치금에서 ${won(total)}이 결제됩니다.`}</p>

      {rejecting && (
        <ModalFrame title="기안 반려" subtitle={`발주 #${orderId}${employeeName ? ` · ${employeeName}` : ''}`} onClose={() => setRejecting(false)} busy={busy}
          footer={<ModalButtons onCancel={() => setRejecting(false)} busy={busy} danger disabled={!reason.trim()} confirmLabel="기안 반려"
            onConfirm={() => run(() => rejectOwnerDraft(orderId, { reason: reason.trim() }), '기안을 반려했습니다.')} />}>
          <ReasonField label="반려 사유" placeholder="예: 지난주에 받은 재고가 남아 있습니다." value={reason} onChange={setReason} />
          <ModalNotes notes={['아직 결제 전이라 예치금은 그대로입니다.', '사유는 직원에게 그대로 보이고, 반려 뒤에는 되돌릴 수 없습니다.']} />
        </ModalFrame>
      )}
    </div>
  );
}
