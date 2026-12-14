import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { cancelProduction } from '../../api/orderAdmApi';
import { Toast } from '../../utils/toast';
import { isStaleDataError } from '../../utils/resultCodes';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';

/**
 * [생산 불가] — 공장이 만들 수 없다고 할 때 이유를 남기고 요청을 닫은 뒤, 같은 상품·수량을 채운 협력사 입고 요청을 연다.
 * 협력사 주문은 돈이 나가므로 자동으로 보내지 않고, 열린 화면에서 사람이 확인하고 보낸다. 출고한 뒤에는 보이지 않는다.
 */
export default function ProductionCancelButton({ orderId, factoryName, stage, onChanged, className }) {
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [toVendor, setToVendor] = useState(true);
  const [busy, setBusy] = useState(false);

  if (stage !== 'WAITING' && stage !== 'IN_PROGRESS') return null;

  const submit = async () => {
    if (!reason.trim()) { Toast.warning('만들 수 없는 이유를 입력해 주세요.'); return; }
    setBusy(true);
    try {
      await cancelProduction(orderId, reason.trim());
      setOpen(false);
      if (toVendor) {
        Toast.success(`생산 요청 #${orderId}을 닫았습니다. 협력사에 보낼 내용을 확인해 주세요.`);
        navigate(`/admin/inbound/new?from=${orderId}`);
      } else {
        Toast.success(`생산 요청 #${orderId}을 생산 불가로 닫았습니다.`);
        onChanged();
      }
    } catch (err) {
      if (isStaleDataError(err)) { setOpen(false); onChanged(); }
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <button type="button" onClick={() => { setReason(''); setToVendor(true); setOpen(true); }} className={className}>생산 불가</button>
      {open && (
        <ModalFrame title="생산 불가" subtitle={`생산 요청 #${orderId} · ${factoryName}`} onClose={() => setOpen(false)} busy={busy}
          footer={<ModalButtons onCancel={() => setOpen(false)} onConfirm={submit} busy={busy} danger
            confirmLabel={toVendor ? '닫고 협력사에 요청' : '생산 요청 닫기'} />}>
          <label className="block">
            <span className="text-xs font-semibold text-slate-600">만들 수 없는 이유</span>
            <input value={reason} maxLength={200} onChange={(e) => setReason(e.target.value)} placeholder="예: 재료 부족, 주문이 밀려 일정이 안 됨"
              className="mt-1 w-full px-3 py-2.5 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30" />
          </label>
          <label className="flex items-start gap-2 text-sm text-slate-700 cursor-pointer">
            <input type="checkbox" checked={toVendor} onChange={(e) => setToVendor(e.target.checked)} className="mt-0.5 w-4 h-4 accent-indigo-600" />
            <span>같은 상품과 수량으로 협력사 입고 요청 작성하기</span>
          </label>
          <ModalNotes notes={[
            '이 생산 요청은 취소로 닫히고 되돌릴 수 없습니다.',
            ...(toVendor ? ['협력사 주문은 아직 나가지 않습니다. 다음 화면에서 협력사와 금액을 확인하고 보내 주세요.'] : []),
          ]} />
        </ModalFrame>
      )}
    </>
  );
}
