import { useState } from 'react';
import { processItems } from '../../api/orderAdmApi';
import { isStaleDataError } from '../../utils/resultCodes';
import { Toast } from '../../utils/toast';
import ModalFrame, { ModalButtons, ModalNotes, ModalSummary } from '../common/ModalFrame';
import ReasonField from './ReasonField';

const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;

const KIND = {
  APPROVED: { label: '승인', title: '품목 승인', amount: '승인 금액', danger: false, notes: ['승인하면 본사 재고에서 수량만큼 빠지고, 되돌릴 수 없습니다.'] },
  REJECTED: {
    label: '반려', title: '품목 반려', amount: '매장에 환불할 금액', danger: true, reason: '반려 사유', placeholder: '예: 해당 상품 단종으로 공급이 어렵습니다.',
    notes: ['반려한 품목 금액만큼 매장 예치금이 환불되고, 되돌릴 수 없습니다.', '사유는 점주와 직원에게 그대로 보입니다.'],
  },
  DELAYED: {
    label: '대기', title: '품목 대기', amount: '대기 금액', danger: false, reason: '대기 사유', placeholder: '예: 본사 재고가 모자라 다음 주 입고 뒤 처리합니다.',
    notes: ['결정을 미뤄 둡니다. 재고와 예치금은 그대로이고, 나중에 승인하거나 반려할 수 있습니다.', '사유는 점주와 직원에게 그대로 보입니다.'],
  },
};

/**
 * 발주 품목 하나 또는 고른 여러 개를 승인·반려·대기로 정하는 확인 창. 반려와 대기는 사유를 적어야 누를 수 있다.
 * 고른 품목은 한 번에 처리된다 (하나라도 안 되면 서버가 아무것도 바꾸지 않는다).
 */
export default function ItemDecisionModal({ orderId, storeName, status, items, quantityKey, onClose, onDone }) {
  const kind = KIND[status];
  const held = items.length === 1 && status === 'DELAYED' ? items[0].processReason : null;   // 이미 대기로 둔 품목이면 사유를 고치는 것
  const [reason, setReason] = useState(held || '');
  const [busy, setBusy] = useState(false);
  const approving = status === 'APPROVED';
  const isShort = (i) => approving && i.hqStock != null && i.hqStock < (i.quantity ?? 0);
  const short = items.filter(isShort);
  const ready = short.length === 0 && (!kind.reason || !!reason.trim());

  const submit = async () => {
    if (!ready) return;
    setBusy(true);
    try {
      await processItems(orderId, items.map((i) => ({ orderDetailId: i.orderDetailId, status, reason: kind.reason ? reason.trim() : null })), quantityKey);
      Toast.success(`품목 ${items.length}개를 ${approving ? '승인했습니다' : status === 'REJECTED' ? '반려했습니다' : '대기로 두었습니다'}.`);
      onDone();
    } catch (err) {
      if (isStaleDataError(err)) onDone();   // 다른 관리자가 먼저 처리했거나 재고가 바뀌었다 → 다시 불러온다
    } finally {
      setBusy(false);
    }
  };

  return (
    <ModalFrame title={kind.title} subtitle={`발주 #${orderId} · ${storeName || '소속 없음'}`} onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onClose} onConfirm={submit} busy={busy} danger={kind.danger} disabled={!ready} confirmLabel={`${items.length}개 품목 ${kind.label}`} />}>
      <ul className="rounded-xl border border-slate-200 divide-y divide-slate-100 max-h-56 overflow-y-auto">
        {items.map((i) => (
          <li key={i.orderDetailId} className="flex items-start justify-between gap-4 px-4 py-2.5 text-sm">
            <div className="min-w-0">
              <p className="font-medium text-slate-800">{i.itemName}</p>
              {approving && i.hqStock != null && (
                <p className={`mt-0.5 text-xs ${isShort(i) ? 'font-semibold text-rose-600' : 'text-slate-500'}`}>
                  본사 재고 {i.hqStock.toLocaleString()} → {isShort(i) ? '부족' : (i.hqStock - (i.quantity ?? 0)).toLocaleString()}
                </p>
              )}
            </div>
            <p className="shrink-0 text-right text-slate-700">{(i.quantity ?? 0).toLocaleString()}개<span className="block text-xs text-slate-500">{won(i.subTotal)}</span></p>
          </li>
        ))}
      </ul>
      <ModalSummary rows={[{ label: `${kind.amount} (${items.length}개 품목)`, value: won(items.reduce((sum, i) => sum + (i.subTotal || 0), 0)), strong: true, tone: kind.danger ? 'danger' : undefined }]} />
      {kind.reason && <ReasonField label={kind.reason} placeholder={kind.placeholder} value={reason} onChange={setReason} hint={items.length > 1 ? `고른 품목 ${items.length}개에 같은 사유가 남습니다.` : null} />}
      {short.length > 0
        ? <ModalNotes tone="danger" notes={[`본사 재고가 모자란 품목이 ${short.length}개 있어 승인할 수 없습니다. 그 품목을 빼고 다시 골라 주세요.`]} />
        : <ModalNotes notes={kind.notes} />}
    </ModalFrame>
  );
}
