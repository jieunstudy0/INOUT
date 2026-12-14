import { useState } from 'react';
import { pauseFactory } from '../../api/stockApi';
import { Toast } from '../../utils/toast';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';

const inputCls = 'mt-1 w-full px-3 py-2.5 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30';

/** 공장 전체 생산 중단 — 이유와 재개 예정일(선택). openCount: 이미 진행 중이라 따로 정해야 하는 요청 수 */
export default function FactoryPauseModal({ factory, openCount, onClose, onPaused }) {
  const [reason, setReason] = useState('');
  const [resumeDate, setResumeDate] = useState('');
  const [busy, setBusy] = useState(false);
  const now = new Date();
  const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;

  const submit = async () => {
    if (!reason.trim()) { Toast.warning('생산을 멈추는 이유를 입력해 주세요.'); return; }
    setBusy(true);
    try {
      await pauseFactory(factory.vendorId, { reason: reason.trim(), resumeDate: resumeDate || null });
      Toast.success(`${factory.name}의 생산을 중단했습니다.`);
      onPaused();
    } catch { /* 오류 문구는 인터셉터가 보여 준다 */ }
    finally { setBusy(false); }
  };

  return (
    <ModalFrame title="생산 중단" subtitle={factory.name} onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onClose} onConfirm={submit} busy={busy} danger confirmLabel="생산 중단" />}>
      <div className="space-y-3">
        <label className="block">
          <span className="text-xs font-semibold text-slate-600">이유</span>
          <input value={reason} maxLength={200} onChange={(e) => setReason(e.target.value)} placeholder="예: 오븐 고장, 정기 점검" className={inputCls} />
        </label>
        <label className="block">
          <span className="text-xs font-semibold text-slate-600">재개 예정일 (선택)</span>
          <input type="date" min={today} value={resumeDate} onChange={(e) => setResumeDate(e.target.value)} className={inputCls} />
        </label>
      </div>
      <ModalNotes notes={[
        '멈춘 동안 이 공장의 상품은 입고 요청과 AI 입고 제안에서 주 협력사가 기본으로 골라집니다.',
        ...(openCount > 0 ? [`진행 중인 요청 ${openCount}건은 그대로 남습니다. 기다릴 수 없는 것은 카드의 [생산 불가]로 협력사에 넘겨 주세요.`] : []),
        '예정일이 되어도 저절로 다시 시작하지 않습니다. 공장에 확인하고 [생산 재개]를 눌러 주세요.',
      ]} />
    </ModalFrame>
  );
}
