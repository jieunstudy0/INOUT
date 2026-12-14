import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { acceptInbound, declineInbound } from '../../api/inboundApi';
import { confirmDialog } from '../../utils/dialog';
import { isStaleDataError } from '../../utils/resultCodes';
import { Toast } from '../../utils/toast';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';

/**
 * 협력사에 보낸 입고 요청의 답. 협력사 계정은 없고, 본사 담당자가 연락을 받아 남긴다.
 * 수락 → 입고 예정(본사 창고로 배송 시작), 거절 → 이유를 남기고 닫고, 원하면 같은 품목으로 다른 협력사에 새로 요청한다.
 */
export default function SupplierReplyButtons({ id, supplierName, onChanged }) {
  const navigate = useNavigate();
  const [busy, setBusy] = useState(false);
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [again, setAgain] = useState(true);

  const run = async (call, done) => {
    setBusy(true);
    try {
      await call();
      setOpen(false);
      done();
    } catch (err) {
      if (isStaleDataError(err)) { setOpen(false); onChanged(); }   // 다른 사람이 먼저 처리한 경우
    } finally {
      setBusy(false);
    }
  };

  const accept = async () => {
    if (!await confirmDialog(`${supplierName}에서 이 요청을 받아들였나요?`, {
      title: '협력사 수락 확인',
      subtitle: `입고 요청 #${id}`,
      notes: ['입고 예정으로 넘어가고, 협력사에서 본사 창고로 오는 배송이 시작됩니다.', '수락한 뒤에는 거절로 되돌릴 수 없습니다.'],
      confirmLabel: '수락했습니다',
      danger: false,
    })) return;
    run(() => acceptInbound(id), () => { Toast.success(`입고 요청 #${id}이 입고 예정으로 넘어갔습니다.`); onChanged(); });
  };

  const decline = () => {
    if (!reason.trim()) { Toast.warning('거절하거나 취소하는 이유를 입력해 주세요.'); return; }
    run(() => declineInbound(id, reason.trim()), () => {
      Toast.success(`입고 요청 #${id}을 닫았습니다.`);
      if (again) navigate(`/admin/inbound/new?from=${id}`);
      else onChanged();
    });
  };

  return (
    <div className="space-y-2">
      <button type="button" onClick={accept} disabled={busy}
        className="w-full py-2.5 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">협력사 수락</button>
      <button type="button" onClick={() => { setReason(''); setAgain(true); setOpen(true); }} disabled={busy}
        className="w-full py-2.5 text-sm font-semibold rounded-lg border border-slate-300 text-slate-600 hover:text-rose-600 hover:border-rose-300 disabled:opacity-50">거절 · 요청 취소</button>
      {open && (
        <ModalFrame title="거절 · 요청 취소" subtitle={`입고 요청 #${id} · ${supplierName}`} onClose={() => setOpen(false)} busy={busy}
          footer={<ModalButtons onCancel={() => setOpen(false)} onConfirm={decline} busy={busy} danger confirmLabel={again ? '닫고 다시 요청' : '요청 닫기'} />}>
          <label className="block">
            <span className="text-xs font-semibold text-slate-600">이유</span>
            <input value={reason} maxLength={200} onChange={(e) => setReason(e.target.value)} placeholder="예: 협력사 품절, 수량을 잘못 적음"
              className="mt-1 w-full px-3 py-2.5 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30" />
          </label>
          <label className="flex items-start gap-2 text-sm text-slate-700 cursor-pointer">
            <input type="checkbox" checked={again} onChange={(e) => setAgain(e.target.checked)} className="mt-0.5 w-4 h-4 accent-indigo-600" />
            <span>같은 품목으로 입고 요청 다시 작성하기</span>
          </label>
          <ModalNotes notes={['이 요청은 취소 · 거절로 닫히고 되돌릴 수 없습니다.', ...(again ? ['새 요청은 아직 나가지 않습니다. 다음 화면에서 보낼 곳을 확인하고 보내 주세요.'] : [])]} />
        </ModalFrame>
      )}
    </div>
  );
}
