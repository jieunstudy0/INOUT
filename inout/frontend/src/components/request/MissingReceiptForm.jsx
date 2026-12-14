import { useState } from 'react';
import { askReceipt, receiveForStore } from '../../api/changeRequestApi';
import { confirmDialog } from '../../utils/dialog';
import { isStaleDataError } from '../../utils/resultCodes';
import { Toast } from '../../utils/toast';
import QtyInput from './QtyInput';

const primary = 'w-full py-3 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50';
const line = 'w-full py-2.5 text-sm font-semibold rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-50';

/**
 * 본사: 수령 확인이 빠진 이상 신고를 푸는 칸.
 * 매장에 수령 확인을 요청하거나, 매장에 물어본 뒤 받은 수량을 대신 적는다 (적은 만큼 매장 재고가 는다).
 */
export default function MissingReceiptForm({ requestId, order, onDone }) {
  const [open, setOpen] = useState(!order.receiptPending);
  // 신고한 수량은 덜 왔거나 못 쓰는 것이므로 빼고 채운다
  const [qty, setQty] = useState(() => Object.fromEntries(order.lines.map((l) => [l.orderDetailId, String(Math.max(0, l.orderedQty - (l.reportedQty || 0)))])));
  const [busy, setBusy] = useState(false);

  const run = async (action, message) => {
    setBusy(true);
    try {
      await action();
      Toast.success(message);
      onDone();
    } catch (err) {
      if (isStaleDataError(err) || err?.resultCode === 'ALREADY_RECEIVED') onDone();
    } finally {
      setBusy(false);
    }
  };

  const submit = async () => {
    const bad = order.lines.find((l) => {
      const v = qty[l.orderDetailId];
      return v === '' || !Number.isInteger(Number(v)) || Number(v) < 0 || Number(v) > l.orderedQty;
    });
    if (bad) { Toast.warning(`[${bad.itemName}] 정상으로 받은 수량은 0 ~ ${bad.orderedQty}개로 입력해 주세요.`); return; }
    const ok = await confirmDialog('매장 대신 수령 처리할까요?', {
      title: '대신 수령 처리',
      confirmLabel: '수령 처리',
      danger: false,
      details: order.lines.map((l) => {
        const now = l.storeStock ?? 0;
        return { label: `${l.itemName} ${qty[l.orderDetailId]}개`, value: `매장 재고 ${now} → ${now + Number(qty[l.orderDetailId])}` };
      }),
      notes: ['매장에 실제로 받은 수량을 확인한 뒤 눌러 주세요. 되돌릴 수 없습니다.', '매장에 알림이 가고, 처리한 사람이 기록에 남습니다.'],
    });
    if (!ok) return;
    run(() => receiveForStore(requestId, order.lines.map((l) => ({ orderDetailId: l.orderDetailId, quantity: Number(qty[l.orderDetailId]) }))),
      '대신 수령 처리했습니다. 이어서 신고한 수량을 확인해 주세요.');
  };

  if (!order.deliveryStatus || order.deliveryStatus === 'READY') {
    return <p className="text-sm text-slate-600 break-keep">아직 출발하지 않은 배송입니다. 발송하고 매장이 받은 뒤에 처리할 수 있습니다.</p>;
  }

  return (
    <>
      <p className="text-sm text-slate-600 break-keep">
        {order.receiptPending
          ? '매장이 아직 수령 확인을 하지 않았습니다. 받은 수량이 정해져야 재고와 환불을 처리할 수 있습니다.'
          : '배송 완료 후 14일이 지나 매장이 수령 확인할 수 없습니다. 매장에 물어보고 받은 수량을 대신 적어 주세요.'}
      </p>
      {order.receiptPending && (
        <div className="space-y-2">
          <button type="button" disabled={busy} onClick={() => run(() => askReceipt(requestId), '매장에 수령 확인을 요청했습니다.')} className={open ? line : primary}>매장에 수령 확인 요청</button>
          {!open && <button type="button" onClick={() => setOpen(true)} className={line}>신고 내용으로 대신 수령 처리</button>}
        </div>
      )}
      {open && (
        <div className="space-y-3 border-t border-slate-100 pt-4">
          <h4 className="text-sm font-bold text-slate-900">매장이 정상으로 받은 수량</h4>
          <p className="text-sm text-slate-600 break-keep">{order.lines.some((l) => l.reportedQty) ? '신고한 수량을 빼고' : '발주한 수량대로'} 채워 두었습니다. 매장에 확인한 수량으로 고쳐 주세요. 적은 만큼 매장 재고에 들어갑니다.</p>
          <ul className="divide-y divide-slate-100">
            {order.lines.map((l) => (
              <li key={l.orderDetailId} className="py-3 space-y-2">
                <p className="text-sm font-semibold text-slate-900">{l.itemName}</p>
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs text-slate-500">발주 {l.orderedQty}{l.reportedQty ? <><br />신고 {l.reportedQty}개</> : ''}</span>
                  <QtyInput value={qty[l.orderDetailId]} max={l.orderedQty} label={`${l.itemName} 정상으로 받은 수량`}
                    onChange={(v) => setQty((prev) => ({ ...prev, [l.orderDetailId]: v }))} />
                </div>
              </li>
            ))}
          </ul>
          <button type="button" disabled={busy} onClick={submit} className={primary}>{busy ? '처리 중...' : '이 수량으로 대신 수령 처리'}</button>
        </div>
      )}
    </>
  );
}
