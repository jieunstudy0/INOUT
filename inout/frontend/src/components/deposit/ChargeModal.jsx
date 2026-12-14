import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import AutoGrowTextarea from '../common/AutoGrowTextarea';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../common/ModalFrame';
import { requestOwnerCharge } from '../../api/depositOwnerApi';
import { prepareCardCharge } from '../../api/cardChargeApi';
import { savePendingCharge } from '../../utils/tossPayments';
import { confirmDialog } from '../../utils/dialog';
import { Toast } from '../../utils/toast';

const QUICK_AMOUNTS = [100_000, 300_000, 500_000, 1_000_000];
const CARD_MIN = 1_000;
const CARD_MAX = 10_000_000;
const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;

/**
 * 예치금 충전 창. 두 가지 방법:
 *  - 카드로 바로 충전: 주문을 만들고 결제 화면(/owner/deposit/card-pay)으로 간다. 결제가 승인되면 본사 승인 없이 바로 더해진다.
 *  - 계좌 입금 후 본사 승인: 지금까지처럼 본사에 충전을 신청한다 (사유 필수).
 * initialAmount·initialReason·changeRequestId: 직원의 예치금 충전 요청에서 넘어오면 금액·사유를 미리 채우고 그 요청과 연결한다.
 */
export default function ChargeModal({ open, onClose, onSuccess, balance, initialAmount = 0, initialReason = '', changeRequestId = null, requesterName = '' }) {
  const navigate = useNavigate();
  const [amount, setAmount] = useState(initialAmount > 0 ? initialAmount : 0);
  const [method, setMethod] = useState('CARD');
  const [reason, setReason] = useState(initialReason);
  const [submitting, setSubmitting] = useState(false);
  if (!open) return null;
  const card = method === 'CARD';
  const setRaw = (n) => setAmount(Math.min(Math.max(0, n), 100_000_000));

  const payByCard = async () => {
    if (amount < CARD_MIN || amount > CARD_MAX) {
      Toast.warning(`카드 충전은 ${won(CARD_MIN)} 이상 ${won(CARD_MAX)} 이하로 할 수 있습니다.`);
      return;
    }
    setSubmitting(true);
    try {
      const prepared = await prepareCardCharge(amount, changeRequestId);
      savePendingCharge({ ...prepared, changeRequestId, requesterName });
      // 머리글·홈에서 연 창은 화면을 옮겨도 남아 있으니 먼저 닫는다
      onClose();
      navigate(`/owner/deposit/card-pay?orderId=${encodeURIComponent(prepared.orderId)}`);
    } catch {
      /* 오류 문구는 인터셉터가 보여 준다 */
      setSubmitting(false);
    }
  };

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
    <ModalFrame title="예치금 충전" busy={submitting} onClose={onClose}
      subtitle={changeRequestId ? `${requesterName ? `직원 ${requesterName}` : '직원'}의 요청 금액을 채워 두었습니다. 필요하면 고쳐서 충전하세요.` : '충전할 금액과 방법을 고르세요.'}
      footer={<ModalButtons onCancel={onClose} busy={submitting} disabled={amount <= 0}
        onConfirm={card ? payByCard : requestToHq}
        confirmLabel={card ? `${won(amount)} 카드 결제로` : `${won(amount)} 본사에 신청`} />}>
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

      <fieldset>
        <legend className="text-xs font-semibold text-slate-600">충전 방법</legend>
        <div className="mt-1 grid gap-2">
          <MethodOption checked={card} onSelect={() => setMethod('CARD')} title="카드로 바로 충전" badge="바로 반영"
            desc={`법인카드로 결제하면 승인 즉시 예치금에 더해집니다. 본사 승인이 필요 없습니다. (${won(CARD_MIN)} ~ ${won(CARD_MAX)})`} />
          <MethodOption checked={!card} onSelect={() => setMethod('TRANSFER')} title="계좌 입금 후 본사 승인"
            desc="본사에 충전을 신청하고, 입금을 확인한 본사가 승인하면 더해집니다." />
        </div>
      </fieldset>

      {!card && (
        <div>
          <label htmlFor="owner-charge-reason" className="block text-xs font-semibold text-slate-600">충전 사유 (필수 · 본사가 보고 판단합니다)</label>
          <AutoGrowTextarea id="owner-charge-reason" minRows={3} maxLength={500} value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="예: 다음 주 원두·우유 발주 예정, 주말 행사 대비"
            className="w-full mt-1 px-4 py-3 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
        </div>
      )}

      <ModalSummary rows={[
        { label: '지금 잔액', value: won(balance) },
        { label: card ? '결제 후 잔액' : '승인되면 잔액', value: won(Number(balance) + amount), strong: true },
      ]} />
      <ModalNotes notes={card
        ? ['다음 화면에서 결제 수단을 고르고 약관에 동의한 뒤 결제합니다.', '결제를 마치기 전에 창을 닫으면 아무것도 결제되지 않습니다.']
        : ['본사가 금액을 조정하거나 반려할 수 있습니다.']} />
    </ModalFrame>
  );
}

function MethodOption({ checked, onSelect, title, desc, badge }) {
  return (
    <label className={`flex gap-3 px-4 py-3 rounded-xl border cursor-pointer ${checked ? 'border-indigo-600 bg-indigo-50/60' : 'border-slate-200 hover:bg-slate-50'}`}>
      <input type="radio" name="owner-charge-method" checked={checked} onChange={onSelect} className="mt-1 accent-indigo-600" />
      <span className="min-w-0">
        <span className="flex items-center gap-2 text-sm font-semibold text-slate-900">
          {title}
          {badge && <span className="px-2 py-0.5 rounded-full text-[11px] font-semibold bg-indigo-600 text-white">{badge}</span>}
        </span>
        <span className="block text-xs text-slate-500 mt-0.5 break-keep">{desc}</span>
      </span>
    </label>
  );
}

