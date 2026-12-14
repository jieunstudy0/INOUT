import { useState } from 'react';
import AutoGrowTextarea from '../common/AutoGrowTextarea';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../common/ModalFrame';
import { requestCardCancel } from '../../api/cardChargeApi';
import { Toast } from '../../utils/toast';

const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;

/**
 * 카드 충전 취소 요청 창 (점주).
 * 돌려받을 수 있는 금액 = 이 결제에서 아직 취소하지 않은 금액과 지금 예치금 잔액 중 작은 쪽. 이미 쓴 돈은 돌려받을 수 없다.
 * 요청만 하고 돈은 움직이지 않는다. 본사가 승인하면 예치금에서 빠지고 결제한 카드로 돌아간다.
 */
export default function CardCancelModal({ charge, balance, onClose, onSuccess }) {
  const max = Math.max(0, Math.min(Number(charge.cancellableAmount || 0), Number(balance || 0)));
  const [amount, setAmount] = useState(max);
  const [reason, setReason] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const limitedByBalance = Number(balance || 0) < Number(charge.cancellableAmount || 0);

  const submit = async () => {
    if (amount < 1 || amount > max) {
      Toast.warning(`${won(1)} 이상 ${won(max)} 이하로 입력해 주세요.`);
      return;
    }
    if (!reason.trim()) {
      Toast.warning('본사가 판단할 수 있게 취소 사유를 적어 주세요.');
      return;
    }
    setSubmitting(true);
    try {
      await requestCardCancel(charge.orderId, { amount, reason: reason.trim() });
      Toast.success('카드 충전 취소를 요청했습니다. 본사가 승인하면 결제한 카드로 돌려드립니다.');
      onSuccess?.();
      onClose();
    } catch {
      /* 오류 문구는 인터셉터가 보여 준다 */
      setSubmitting(false);
    }
  };

  return (
    <ModalFrame title="카드 충전 취소 요청" busy={submitting} onClose={onClose}
      subtitle={`${charge.approvedAt ? new Date(charge.approvedAt).toLocaleDateString('ko-KR') : ''} 카드 충전 ${won(charge.amount)} · ${charge.cardNumber || '카드'}`}
      footer={<ModalButtons onCancel={onClose} busy={submitting} disabled={max < 1 || amount < 1}
        onConfirm={submit} confirmLabel={`${won(amount)} 취소 요청`} cancelLabel="닫기" />}>
      <div>
        <label htmlFor="card-cancel-amount" className="text-xs font-semibold text-slate-600">돌려받을 금액</label>
        <div className="relative mt-1">
          <input id="card-cancel-amount" type="text" inputMode="numeric" value={amount ? amount.toLocaleString('ko-KR') : ''}
            onChange={(e) => setAmount(Math.min(max, Number(e.target.value.replace(/[^0-9]/g, '')) || 0))} placeholder="0"
            className="w-full pl-4 pr-10 py-3 text-right text-lg tabular-nums border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
          <span className="absolute right-4 top-1/2 -translate-y-1/2 text-sm text-slate-500">원</span>
        </div>
        <div className="flex flex-wrap items-center gap-2 mt-2 text-xs text-slate-500">
          <span>최대 {won(max)}</span>
          {amount !== max && max > 0 && (
            <button type="button" onClick={() => setAmount(max)} className="px-3 py-1 rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">최대로</button>
          )}
        </div>
      </div>

      <div>
        <label htmlFor="card-cancel-reason" className="block text-xs font-semibold text-slate-600">취소 사유 (필수 · 본사가 보고 판단합니다)</label>
        <AutoGrowTextarea id="card-cancel-reason" minRows={2} maxLength={300} value={reason}
          onChange={(e) => setReason(e.target.value)} placeholder="예: 금액을 잘못 입력해 충전함"
          className="w-full mt-1 px-4 py-3 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
      </div>

      <ModalSummary rows={[
        { label: '이 결제에서 취소할 수 있는 금액', value: won(charge.cancellableAmount) },
        { label: '지금 예치금', value: won(balance) },
        { label: '취소되면 예치금', value: won(Number(balance || 0) - amount), strong: true },
      ]} />
      <ModalNotes notes={[
        '본사가 승인하면 예치금에서 빠지고, 결제한 카드로 돌려드립니다. 계좌로는 돌려드리지 않습니다.',
        limitedByBalance
          ? '이미 발주 등에 쓴 돈은 돌려받을 수 없어, 지금 예치금까지만 요청할 수 있습니다.'
          : '본사 승인 전까지는 요청을 거둘 수 있습니다.',
        '카드사에 따라 카드 명세서에 반영되기까지 며칠 걸릴 수 있습니다.',
      ]} />
    </ModalFrame>
  );
}
