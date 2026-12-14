import { useState } from 'react';
import { receiveHqInbound } from '../../api/orderAdmApi';
import { remainingOf } from '../../utils/inboundStage';
import { isStaleDataError } from '../../utils/resultCodes';
import { Toast } from '../../utils/toast';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';

/**
 * 입고 검수 — 받은 수량을 넣고 [이대로 입고]. 받은 만큼만 본사 재고가 늘어난다.
 * 자체 공장에서 온 물건은 품목마다 로트 번호(필수)와 유통기한(선택)을 함께 적는다.
 */
export default function InboundInspectModal({ id, order, onClose, onChanged }) {
  const lines = (order.items || []).filter((i) => i.status === 'APPROVED' && remainingOf(i) > 0);
  const noPartial = order.allowPartialInbound === false;   // [한 번에 받기]로 만든 요청은 덜 와도 기다리지 않는다
  const [qty, setQty] = useState(() => Object.fromEntries(lines.map((i) => [i.orderDetailId, String(remainingOf(i))])));
  const [lots, setLots] = useState(() => Object.fromEntries(lines.map((i) => [i.orderDetailId, { lotNo: i.lotNo || '', expiryDate: i.expiryDate || '' }])));
  const [closeRest, setCloseRest] = useState(noPartial);
  const [busy, setBusy] = useState(false);

  const valueOf = (i) => Number(qty[i.orderDetailId]);
  const valid = (i) => qty[i.orderDetailId] !== '' && Number.isInteger(valueOf(i)) && valueOf(i) >= 0 && valueOf(i) <= remainingOf(i);
  const shortLeft = lines.reduce((sum, i) => sum + (valid(i) ? remainingOf(i) - valueOf(i) : 0), 0);
  const setLot = (i, patch) => setLots((p) => ({ ...p, [i.orderDetailId]: { ...p[i.orderDetailId], ...patch } }));

  const receive = async () => {
    const bad = lines.find((i) => !valid(i));
    if (bad) { Toast.warning(`${bad.itemName}의 받은 수량은 0 ~ ${remainingOf(bad)}개로 입력해 주세요.`); return; }
    const noLot = order.production && lines.find((i) => valueOf(i) > 0 && !lots[i.orderDetailId].lotNo.trim());
    if (noLot) { Toast.warning(`${noLot.itemName}의 로트 번호를 입력해 주세요.`); return; }
    const total = lines.reduce((sum, i) => sum + valueOf(i), 0);
    const close = shortLeft > 0 && (closeRest || noPartial);
    if (total === 0 && !close) { Toast.warning('받은 수량을 1개 이상 입력하거나, 더 들어오지 않으면 [남은 수량 취소]를 골라 주세요.'); return; }
    setBusy(true);
    try {
      await receiveHqInbound(id, lines.map((i) => {
        const lot = order.production ? lots[i.orderDetailId] : {};
        return {
          orderDetailId: i.orderDetailId, receivedQuantity: valueOf(i),
          ...(lot.lotNo?.trim() ? { lotNo: lot.lotNo.trim() } : {}), ...(lot.expiryDate ? { expiryDate: lot.expiryDate } : {}),
        };
      }), close);
      Toast.success(shortLeft === 0 ? `입고 요청 #${id}의 입고가 끝났습니다. 본사 재고가 늘었습니다.`
        : close ? `받은 ${total.toLocaleString()}개만 입고하고, 남은 ${shortLeft.toLocaleString()}개는 취소해 닫았습니다.`
          : `받은 ${total.toLocaleString()}개를 입고했습니다. 남은 ${shortLeft.toLocaleString()}개는 들어오면 다시 검수해 주세요.`);
      onClose();
      onChanged();
    } catch (err) {
      if (isStaleDataError(err)) { onClose(); onChanged(); }
    } finally {
      setBusy(false);
    }
  };

  const lotInput = 'mt-1 w-full font-normal px-3 py-2 text-xs bg-white border border-slate-300 rounded-xl focus:outline-none focus:border-indigo-600';
  return (
    <ModalFrame title="입고 검수" subtitle={`입고 요청 #${id} · ${order.vendorName} → 본사 중앙창고`} onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onClose} onConfirm={receive} busy={busy} confirmLabel="이대로 입고" />}>
      <ModalNotes notes={[
        '아직 들어오지 않은 수량이 채워져 있습니다. 이번에 덜 왔거나 파손된 만큼 줄여 주세요.',
        ...(order.production ? ['공장 출고 때 적은 로트 번호와 유통기한이 채워져 있습니다. 실물과 다르면 고쳐 주세요.'] : []),
        '받은 만큼만 본사 재고가 늘어나고, 입고 뒤에는 되돌릴 수 없습니다.',
      ]} />
      <ul className="rounded-xl bg-slate-50 divide-y divide-slate-200/70">
        {lines.map((i) => (
          <li key={i.orderDetailId} className="px-5 py-3 flex items-center gap-3">
            <div className="flex-1 min-w-0">
              <p className="text-sm font-semibold text-slate-800 truncate">{i.itemName}</p>
              <p className="text-xs text-slate-500">
                요청 {(i.quantity ?? 0).toLocaleString()}개{(i.receivedQuantity ?? 0) > 0 && ` · 이미 받음 ${i.receivedQuantity.toLocaleString()}개`} · 남은 {remainingOf(i).toLocaleString()}개
                {valid(i) && valueOf(i) < remainingOf(i) && <span className="ml-1 text-rose-600 font-semibold">· 이번에 덜 옴 {(remainingOf(i) - valueOf(i)).toLocaleString()}개</span>}
              </p>
              {i.lineNote && <p className="text-xs text-amber-800 mt-0.5">검수 기준: {i.lineNote}</p>}
              {order.production && (
                <div className="mt-2 grid grid-cols-2 gap-2">
                  <label className="block text-xs font-semibold text-slate-600">로트 번호 (필수)
                    <input value={lots[i.orderDetailId].lotNo} maxLength={40} aria-label={`${i.itemName} 로트 번호`} placeholder="예: L20261201-1"
                      onChange={(e) => setLot(i, { lotNo: e.target.value })} className={lotInput} />
                  </label>
                  <label className="block text-xs font-semibold text-slate-600">유통기한 (선택)
                    <input type="date" value={lots[i.orderDetailId].expiryDate} aria-label={`${i.itemName} 유통기한`}
                      onChange={(e) => setLot(i, { expiryDate: e.target.value })} className={lotInput} />
                  </label>
                </div>
              )}
            </div>
            <input type="number" min="0" max={remainingOf(i)} aria-label={`${i.itemName} 이번에 받은 수량`} value={qty[i.orderDetailId]}
              onChange={(e) => setQty((p) => ({ ...p, [i.orderDetailId]: e.target.value }))}
              className="w-24 px-3 py-2 text-sm text-right bg-white border border-slate-300 rounded-xl focus:outline-none focus:border-indigo-600" />
          </li>
        ))}
      </ul>
      {shortLeft > 0 && (noPartial ? (
        <ModalNotes tone="danger" notes={[`덜 받은 ${shortLeft.toLocaleString()}개는 취소됩니다.`, '이 입고 요청은 [한 번에 받기]로 만들어져, 받은 만큼만 입고하고 닫습니다.']} />
      ) : (
        <fieldset className="rounded-xl border border-amber-200 bg-amber-50/60 px-4 py-3 space-y-2">
          <legend className="px-1 text-sm font-semibold text-amber-800">덜 받은 {shortLeft.toLocaleString()}개는 어떻게 할까요?</legend>
          <label className="flex items-start gap-2 text-sm text-slate-700 cursor-pointer">
            <input type="radio" name="close-remaining" checked={!closeRest} onChange={() => setCloseRest(false)} className="mt-1 accent-indigo-600" />
            <span><b>남은 수량 기다리기</b> — 입고 예정으로 남겨 두고, 나머지가 도착하면 다시 검수합니다.</span>
          </label>
          <label className="flex items-start gap-2 text-sm text-slate-700 cursor-pointer">
            <input type="radio" name="close-remaining" checked={closeRest} onChange={() => setCloseRest(true)} className="mt-1 accent-rose-600" />
            <span><b>남은 수량 취소</b> — 더 들어오지 않습니다. 받은 만큼만 입고하고 이 요청을 닫습니다.</span>
          </label>
        </fieldset>
      ))}
    </ModalFrame>
  );
}
