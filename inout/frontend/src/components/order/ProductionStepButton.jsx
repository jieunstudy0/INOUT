import { useState } from 'react';
import { startProduction, shipProduction } from '../../api/orderAdmApi';
import { Toast } from '../../utils/toast';
import { confirmDialog } from '../../utils/dialog';
import { isStaleDataError } from '../../utils/resultCodes';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';

const inputCls = 'mt-1 w-full font-normal px-3 py-2 text-sm bg-white border border-slate-300 rounded-xl focus:outline-none focus:border-indigo-600';

/**
 * 생산 요청을 다음 단계로 넘기는 버튼 하나: 생산 대기면 [생산 시작], 생산 중이면 [공장 출고](로트 번호를 적는 창), 그 뒤에는 아무것도 없음.
 * 입고 요청 상세와 [상품·재고 › 공장]의 할 일 카드가 같이 쓴다.
 * lines: [{ orderDetailId, itemName, quantity, lineNote }]
 */
export default function ProductionStepButton({ orderId, factoryName, stage, lines, onChanged, className }) {
  const [busy, setBusy] = useState(false);
  const [lots, setLots] = useState(null);   // 공장 출고 창: orderDetailId → { lotNo, expiryDate }. null이면 닫힘

  const run = async (call, message) => {
    setBusy(true);
    try {
      await call();
      Toast.success(message);
      setLots(null);
      onChanged();
    } catch (err) {
      if (isStaleDataError(err)) { setLots(null); onChanged(); }   // 다른 사람이 먼저 넘긴 경우
    } finally {
      setBusy(false);
    }
  };

  const handleStart = async () => {
    const ok = await confirmDialog(`${factoryName}에서 생산을 시작했나요?`, {
      title: '생산 시작 확인',
      subtitle: `생산 요청 #${orderId}`,
      details: lines.map((l) => ({ label: l.itemName, value: `${(l.quantity ?? 0).toLocaleString()}개` })),
      notes: ['생산 중으로 바뀌고, 생산 대기로 되돌릴 수 없습니다.'],
      confirmLabel: '생산 시작',
      danger: false,
    });
    if (ok) run(() => startProduction(orderId), '생산 중으로 바꿨습니다.');
  };

  const handleShip = () => {
    const noLot = lines.find((l) => !lots[l.orderDetailId]?.lotNo?.trim());
    if (noLot) { Toast.warning(`${noLot.itemName}의 로트 번호를 입력해 주세요.`); return; }
    run(() => shipProduction(orderId, lines.map((l) => ({
      orderDetailId: l.orderDetailId,
      lotNo: lots[l.orderDetailId].lotNo.trim(),
      expiryDate: lots[l.orderDetailId].expiryDate || null,
    }))), '공장 출고를 기록했습니다. 본사 창고로 오는 배송이 시작됐습니다.');
  };

  const setLot = (id, patch) => setLots((prev) => ({ ...prev, [id]: { ...prev[id], ...patch } }));

  if (stage === 'WAITING') return <button type="button" onClick={handleStart} disabled={busy} className={className}>생산 시작</button>;
  if (stage !== 'IN_PROGRESS') return null;

  return (
    <>
      <button type="button" onClick={() => setLots({})} disabled={busy} className={className}>공장 출고</button>
      {lots && (
        <ModalFrame title="공장 출고" subtitle={`생산 요청 #${orderId} · ${factoryName} → 본사 중앙창고`}
          onClose={() => setLots(null)} busy={busy}
          footer={<ModalButtons onCancel={() => setLots(null)} onConfirm={handleShip} busy={busy} confirmLabel="출고 기록" />}>
          <ModalNotes notes={[
            '공장이 알려 준 로트 번호(만든 날·회차)를 품목마다 적어 주세요. 유통기한은 선택입니다.',
            '출고를 기록하면 본사 창고로 오는 배송이 시작되고, 생산 중으로 되돌릴 수 없습니다.',
          ]} />
          <ul className="rounded-xl bg-slate-50 divide-y divide-slate-200/70">
            {lines.map((l) => (
              <li key={l.orderDetailId} className="px-5 py-3">
                <p className="text-sm font-semibold text-slate-800">{l.itemName} <span className="font-normal text-slate-500">{(l.quantity ?? 0).toLocaleString()}개</span></p>
                {l.lineNote && <p className="text-xs text-amber-800 mt-0.5">요청 사항: {l.lineNote}</p>}
                <div className="mt-2 grid grid-cols-2 gap-2">
                  <label className="block text-[11px] font-semibold text-slate-600">로트 번호 (필수)
                    <input value={lots[l.orderDetailId]?.lotNo || ''} maxLength={40} placeholder="예: L20261201-1" aria-label={`${l.itemName} 로트 번호`}
                      onChange={(e) => setLot(l.orderDetailId, { lotNo: e.target.value })} className={inputCls} />
                  </label>
                  <label className="block text-[11px] font-semibold text-slate-600">유통기한 (선택)
                    <input type="date" value={lots[l.orderDetailId]?.expiryDate || ''} aria-label={`${l.itemName} 유통기한`}
                      onChange={(e) => setLot(l.orderDetailId, { expiryDate: e.target.value })} className={inputCls} />
                  </label>
                </div>
              </li>
            ))}
          </ul>
        </ModalFrame>
      )}
    </>
  );
}
