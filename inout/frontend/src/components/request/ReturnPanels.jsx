import { useState } from 'react';
import { receiveReturn, sendReturn } from '../../api/changeRequestApi';
import { confirmDialog } from '../../utils/dialog';
import { isStaleDataError } from '../../utils/resultCodes';
import { formatDateTime } from '../../utils/stockCount';
import { Toast } from '../../utils/toast';
import QtyInput from './QtyInput';

const card = 'rounded-2xl border border-slate-200 bg-white p-5 space-y-4';
const primary = 'w-full py-3 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50';
const waitingOf = (wrong) => wrong.items.filter((w) => w.confirmedQty > 0 && w.restockedQty == null);

/** 매장: 잘못 온 상품을 본사로 보냈다고 알리는 칸. 재고는 본사가 받을 때 바뀐다 */
export function ReturnSendPanel({ requestId, wrong, onDone }) {
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);

  const submit = async () => {
    setBusy(true);
    try {
      await sendReturn(requestId, note.trim() || null);
      Toast.success('본사에 보냈다고 알렸습니다.');
      onDone();
    } catch (err) {
      if (isStaleDataError(err)) onDone();
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className={card}>
      <h3 className="text-base font-bold text-slate-900">잘못 온 상품 돌려보내기</h3>
      <ul className="text-sm text-slate-800 space-y-1">
        {waitingOf(wrong).map((w) => <li key={w.itemId} className="flex justify-between gap-3"><span>{w.itemName}</span><b className="shrink-0">{w.confirmedQty}개</b></li>)}
      </ul>
      <label className="block text-sm text-slate-700">
        택배사·송장번호 (선택)
        <input type="text" maxLength={100} value={note} onChange={(e) => setNote(e.target.value)} placeholder="예: CJ대한통운 1234-5678"
          className="block w-full mt-1 px-3 py-2.5 text-sm border border-slate-300 rounded-lg focus:outline-none focus:border-indigo-600" />
      </label>
      <button type="button" disabled={busy} onClick={submit} className={primary}>{busy ? '처리 중...' : '본사로 보냈어요'}</button>
    </section>
  );
}

/** 본사: 돌려받은 상품 가운데 다시 팔 수 있는 만큼 본사 재고에 넣고 정리하는 칸 */
export function ReturnReceivePanel({ requestId, wrong, onDone }) {
  const items = waitingOf(wrong);
  const [qty, setQty] = useState(() => Object.fromEntries(items.map((w) => [w.itemId, String(w.confirmedQty)])));
  const [busy, setBusy] = useState(false);

  const submit = async () => {
    const bad = items.find((w) => qty[w.itemId] === '' || !Number.isInteger(Number(qty[w.itemId])) || Number(qty[w.itemId]) < 0 || Number(qty[w.itemId]) > w.confirmedQty);
    if (bad) { Toast.warning(`[${bad.itemName}] 재고에 넣을 수량은 0 ~ ${bad.confirmedQty}개로 입력해 주세요.`); return; }
    const ok = await confirmDialog('잘못 간 상품을 정리할까요?', {
      title: '돌려받기',
      confirmLabel: '정리하기',
      danger: false,
      details: items.map((w) => {
        const n = Number(qty[w.itemId]);
        return { label: `${w.itemName} ${w.confirmedQty}개 중 ${n}개 재고에 넣기`, value: n === 0 ? '본사 재고 그대로' : `본사 재고 ${w.hqStock} → ${w.hqStock + n}` };
      }),
      notes: ['재고에 넣지 않은 수량은 못 쓰거나 돌려받지 않은 것으로 끝냅니다.', '한 번 정리하면 되돌릴 수 없습니다.'],
    });
    if (!ok) return;
    setBusy(true);
    try {
      await receiveReturn(requestId, items.map((w) => ({ itemId: w.itemId, restockQuantity: Number(qty[w.itemId]) })));
      Toast.success('잘못 간 상품을 정리했습니다.');
      onDone();
    } catch (err) {
      if (isStaleDataError(err)) onDone();
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className={card}>
      <h3 className="text-base font-bold text-slate-900">잘못 간 상품 돌려받기</h3>
      <p className={`rounded-lg px-3 py-2 text-sm break-keep ${wrong.sentAt ? 'bg-sky-50 text-sky-900' : 'bg-slate-50 text-slate-600'}`}>
        {wrong.sentAt ? <>매장이 {formatDateTime(wrong.sentAt)}에 보냈습니다.{wrong.note && <> ({wrong.note})</>}</> : '매장이 아직 보냈다고 알리지 않았습니다. 기사님이 직접 가져왔거나 돌려받지 않기로 했으면 바로 정리해도 됩니다.'}
      </p>
      <ul className="divide-y divide-slate-100">
        {items.map((w) => (
          <li key={w.itemId} className="py-3 space-y-2">
            <p className="text-sm font-semibold text-slate-900">{w.itemName} <span className="font-normal text-slate-500">잘못 간 {w.confirmedQty}개</span></p>
            <div className="flex items-center justify-between gap-2">
              <span className="text-sm text-slate-700">본사 재고에 넣을 수량</span>
              <QtyInput value={qty[w.itemId]} max={w.confirmedQty} label={`${w.itemName} 재고에 넣을 수량`} onChange={(v) => setQty((prev) => ({ ...prev, [w.itemId]: v }))} />
            </div>
            <p className="text-xs text-slate-500">본사 재고 {w.hqStock} → {w.hqStock + (Number(qty[w.itemId]) || 0)}</p>
          </li>
        ))}
      </ul>
      <button type="button" disabled={busy} onClick={submit} className={primary}>{busy ? '처리 중...' : '받은 상품 정리하기'}</button>
    </section>
  );
}
