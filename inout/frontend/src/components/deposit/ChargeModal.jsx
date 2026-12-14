import { useState } from 'react';
import AutoGrowTextarea from '../common/AutoGrowTextarea';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../common/ModalFrame';
import { requestOwnerCharge } from '../../api/depositOwnerApi';
import { confirmDialog } from '../../utils/dialog';
import { Toast } from '../../utils/toast';

const QUICK_AMOUNTS = [100_000, 300_000, 500_000, 1_000_000];
const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;

/**
 * 예치금 충전 신청 창. 본사가 입금을 확인하고 승인하면 매장 예치금에 더해진다 (사유 필수).
 * initialAmount·initialReason·changeRequestId: 직원의 예치금 충전 요청에서 넘어오면 금액·사유를 미리 채우고 그 요청과 연결한다.
 */
export default function ChargeModal({ open, onClose, onSuccess, balance, initialAmount = 0, initialReason = '', changeRequestId = null, requesterName = '' }) {
  const [amount, setAmount] = useState(initialAmount > 0 ? initialAmount : 0);
  const [reason, setReason] = useState(initialReason);
  const [submitting, setSubmitting] = useState(false);
  if (!open) return null;
  const setRaw = (n) => setAmount(Math.min(Math.max(0, n), 100_000_000));

  const requestToHq = async () => {
    if (!reason.trim()) {
      Toast.warning('본사가 판단할 수 있게 충전 사유를 적어 주세요.');
      return;
    }
    const okCharge = await confirmDialog('이 금액으로 예치금 충전을 신청할까요?', {
      title: '충전 신청 확인',
      details: [
        { label: '신청 금액', value: won(amount), strong: true },
        { label: '충전 사유', value: reason.trim() },
      ],
      notes: ['본사가 입금을 확인하고 승인하면 매장 예치금에 더해집니다.', '본사가 금액을 조정하거나 반려할 수 있습니다.'],
      confirmLabel: `${won(amount)} 신청`,
      danger: false,
    });
    if (!okCharge) return;
    setSubmitting(true);
    try {
      await requestOwnerCharge({ amount, reason: reason.trim(), changeRequestId });
      Toast.success(changeRequestId
        ? '예치금 충전 신청이 완료되었습니다. 본사가 처리하면 직원의 요청에도 결과가 반영됩니다.'
        : '예치금 충전 신청이 완료되었습니다.');
      onSuccess?.();
      onClose();
    } catch {
      /* toast */
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <ModalFrame title="예치금 충전 신청" busy={submitting} onClose={onClose}
      subtitle={changeRequestId ? `${requesterName ? `직원 ${requesterName}` : '직원'}의 요청 금액을 채워 두었습니다. 필요하면 고쳐서 신청하세요.` : '충전할 금액과 사유를 적어 주세요.'}
      footer={<ModalButtons onCancel={onClose} busy={submitting} disabled={amount <= 0}
        onConfirm={requestToHq}
        confirmLabel={`${won(amount)} 본사에 신청`} />}>
      <div>
        <label htmlFor="owner-charge-amount" className="text-xs font-semibold text-slate-600">충전 금액</label>
        <div className="relative mt-1">
          <input id="owner-charge-amount" type="text" inputMode="numeric" value={amount ? amount.toLocaleString('ko-KR') : ''}
            onChange={(e) => setRaw(Number(e.target.value.replace(/[^0-9]/g, '')))} placeholder="0"
            className="w-full pl-4 pr-10 py-3 text-right text-lg tabular-nums border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
          <span className="absolute right-4 top-1/2 -translate-y-1/2 text-sm text-slate-500">원</span>
        </div>
        <div className="flex flex-wrap gap-2 mt-2">
          {QUICK_AMOUNTS.map((n) => (
            <button key={n} type="button" onClick={() => setRaw(amount + n)}
              className="px-3 py-1.5 text-xs rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">+{n / 10_000}만</button>
          ))}
          {amount > 0 && <button type="button" onClick={() => setAmount(0)} className="px-3 py-1.5 text-xs text-slate-500 underline underline-offset-2">지우기</button>}
        </div>
      </div>

      <div>
        <label htmlFor="owner-charge-reason" className="block text-xs font-semibold text-slate-600">충전 사유 (필수 · 본사가 보고 판단합니다)</label>
        <AutoGrowTextarea id="owner-charge-reason" minRows={3} maxLength={500} value={reason}
          onChange={(e) => setReason(e.target.value)}
          placeholder="예: 다음 주 원두·우유 발주 예정, 주말 행사 대비"
          className="w-full mt-1 px-4 py-3 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
      </div>

      <ModalSummary rows={[
        { label: '지금 잔액', value: won(balance) },
        { label: '승인되면 잔액', value: won(Number(balance) + amount), strong: true },
      ]} />
      <ModalNotes notes={['본사가 금액을 조정하거나 반려할 수 있습니다.']} />
    </ModalFrame>
  );
}
