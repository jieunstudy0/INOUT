import { useState } from 'react';
import { confirmChangeRequest, refundChangeRequest, resendChangeRequest } from '../../api/changeRequestApi';
import { confirmDialog } from '../../utils/dialog';
import { isStaleDataError } from '../../utils/resultCodes';
import { Toast } from '../../utils/toast';
import MissingReceiptForm from './MissingReceiptForm';
import QtyInput from './QtyInput';
import { ReturnReceivePanel } from './ReturnPanels';
import WrongItemPicker from './WrongItemPicker';

const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;
const field = 'border border-slate-300 rounded-lg bg-white text-sm focus:outline-none focus:border-indigo-600';
const primary = 'w-full py-3 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50';

/** 매장 기록에 들어 있는지 — 서버 IssueStoreStock과 같다 */
const STORE_STOCK = {
  IN_STOCK: '받은 수량에 들어 있음 → 매장 재고에서 빼기',
  NOT_COUNTED: '받을 때 이미 빼고 적음 → 매장 재고 그대로',
  ADJUSTED: '점주가 이미 재고에서 뺌 → 매장 재고 그대로',
};

const valid = (v, max) => v !== '' && Number.isInteger(Number(v)) && Number(v) >= 0 && Number(v) <= max;
const change = (from, diff) => `${from} → ${from + diff}`;

/** 1단계. 신고한 수량이 맞는지 보고, 물건이 실제로 있는 곳에 맞게 매장·본사 재고를 고친다 */
function ConfirmForm({ requestId, damaged, wrong, lines, onDone }) {
  const [rows, setRows] = useState(() => Object.fromEntries(lines.map((l) => {
    // 품목 없이 보낸 예전 신고는 매장이 덜 받았다고 적은 수량을 채워 둔다
    const qty = l.reportedQty ?? (damaged || wrong?.items.length > 0 ? 0 : l.unaccountedQty);
    return [l.orderDetailId, { qty: String(qty), store: l.unaccountedQty > 0 && l.unaccountedQty >= qty ? 'NOT_COUNTED' : 'IN_STOCK', backToHq: wrong ? 'yes' : '' }];
  })));
  const [came, setCame] = useState(() => (wrong?.items || []).map((w) => ({ itemId: w.itemId, name: w.itemName, quantity: String(w.reportedQty), fixed: true, hqStock: w.hqStock })));
  const [busy, setBusy] = useState(false);
  const set = (id, next) => setRows((prev) => ({ ...prev, [id]: { ...prev[id], ...next } }));

  const submit = async () => {
    const bad = lines.find((l) => !valid(rows[l.orderDetailId].qty, l.orderedQty));
    if (bad) { Toast.warning(`[${bad.itemName}] 확인한 수량은 0 ~ ${bad.orderedQty}개로 입력해 주세요.`); return; }
    const badCame = came.find((c) => !valid(c.quantity, 1000));
    if (badCame) { Toast.warning(`[${badCame.name}] 잘못 간 수량은 0 ~ 1,000개로 입력해 주세요.`); return; }
    const wrongs = came.filter((c) => Number(c.quantity) > 0);
    const problems = lines.filter((l) => Number(rows[l.orderDetailId].qty) > 0);
    if (problems.length === 0 && wrongs.length === 0) { Toast.warning('확인한 수량이 모두 0개입니다. 문제가 없는 신고는 아래에서 사유를 적어 반려해 주세요.'); return; }
    const unset = !damaged && problems.find((l) => !rows[l.orderDetailId].backToHq);
    if (unset) { Toast.warning(`[${unset.itemName}] 덜 간 물건이 창고에 있었는지 골라 주세요.`); return; }

    const ok = await confirmDialog('확인한 수량을 재고에 반영할까요?', {
      title: '수량 확인',
      confirmLabel: '반영하기',
      danger: false,
      details: [...problems.map((l) => {
        const r = rows[l.orderDetailId];
        const effects = [r.store === 'IN_STOCK' && `매장 재고 -${r.qty}`, r.backToHq === 'yes' && `본사 재고 +${r.qty}`].filter(Boolean);
        return { label: `${l.itemName} ${r.qty}개`, value: effects.join(', ') || '재고 그대로' };
      }), ...wrongs.map((c) => ({ label: `잘못 간 ${c.name} ${c.quantity}개`, value: `본사 재고 -${c.quantity}` }))],
      notes: ['한 번 반영하면 되돌릴 수 없습니다.', problems.length > 0 && '이어서 다시 보내거나 환불할 수 있습니다.', wrongs.length > 0 && '매장에 잘못 온 상품을 본사로 보내 달라고 알립니다.'].filter(Boolean),
    });
    if (!ok) return;
    setBusy(true);
    try {
      await confirmChangeRequest(requestId, lines.map((l) => {
        const r = rows[l.orderDetailId];
        return { orderDetailId: l.orderDetailId, quantity: Number(r.qty), storeStock: Number(r.qty) > 0 ? r.store : null, backToHq: r.backToHq === 'yes' };
      }), came.map((c) => ({ itemId: c.itemId, quantity: Number(c.quantity) })));
      Toast.success('수량을 확인해 재고에 반영했습니다.');
      onDone();
    } catch (err) {
      if (isStaleDataError(err) || ['STORE_STOCK_SHORTAGE', 'STOCK_SHORTAGE'].includes(err?.resultCode)) onDone();
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <p className="text-sm text-slate-600 break-keep">
        {damaged ? '못 쓰는 수량을 확인하면 매장 재고에서 뺍니다. 파손품은 본사 재고로 되돌리지 않습니다.'
          : wrong ? '잘못 간 상품은 본사 재고에서 빼고, 주문했는데 못 받은 품목은 창고에 있는지에 맞게 본사 재고로 되돌립니다.' : '덜 간 수량을 확인하고, 물건이 어디 있는지에 맞게 재고를 고칩니다.'}
      </p>
      {wrong && (
        <div className="space-y-2">
          <h4 className="text-sm font-bold text-slate-900">잘못 간 상품</h4>
          <WrongItemPicker value={came} onChange={setCame} renderNote={(c) => c.hqStock != null && (
            <p className="mt-1 text-xs text-slate-500">본사 재고 <b className="text-rose-600">{change(c.hqStock, -(Number(c.quantity) || 0))}</b></p>
          )} />
        </div>
      )}
      {wrong && lines.length > 0 && <h4 className="text-sm font-bold text-slate-900">주문했는데 못 받은 품목</h4>}
      <ul className="divide-y divide-slate-100">
        {lines.map((l) => {
          const r = rows[l.orderDetailId];
          const n = Number(r.qty) || 0;
          return (
            <li key={l.orderDetailId} className="py-4 space-y-3">
              <div>
                <p className="text-sm font-semibold text-slate-900">{l.itemName}</p>
                <p className="text-xs text-slate-500 mt-0.5">{l.reportedQty ? `신고 ${l.reportedQty}개 · ` : ''}발주 {l.orderedQty} · 받음 {l.receivedQty ?? '기록 없음'}</p>
              </div>
              {l.receivedQty == null ? <p className="text-sm text-slate-500">받은 수량 기록이 없어 재고로 처리할 수 없습니다.</p> : (
                <div className="flex items-center justify-between gap-2">
                  <span className="text-sm text-slate-700">{damaged ? '파손된 수량' : wrong ? '못 받은 수량' : '덜 간 수량'}</span>
                  <QtyInput value={r.qty} max={l.orderedQty} label={`${l.itemName} 확인한 수량`} onChange={(qty) => set(l.orderDetailId, { qty })} />
                </div>
              )}
              {n > 0 && (
                <>
                  <label className="block text-sm text-slate-700">
                    매장 재고
                    <select value={r.store} onChange={(e) => set(l.orderDetailId, { store: e.target.value })} className={`${field} block w-full mt-1 px-2 py-2`}>
                      {Object.entries(STORE_STOCK).map(([k, label]) => <option key={k} value={k}>{label}</option>)}
                    </select>
                  </label>
                  {!damaged && (
                    <fieldset className="text-sm text-slate-700">
                      <legend className="mb-1">{wrong ? '주문한 물건은' : '덜 간 물건은'} 어디 있었나요?</legend>
                      {[['yes', '본사 창고에 남아 있었음 → 본사 재고에 더하기'], ['no', '배송 중 분실 → 본사 재고 그대로']].map(([k, label]) => (
                        <label key={k} className="flex items-start gap-2 py-1 cursor-pointer">
                          <input type="radio" name={`hq-${l.orderDetailId}`} checked={r.backToHq === k} onChange={() => set(l.orderDetailId, { backToHq: k })} className="mt-1 accent-indigo-600" />
                          {label}
                        </label>
                      ))}
                    </fieldset>
                  )}
                  <dl className="rounded-lg bg-slate-50 px-3 py-2 text-sm space-y-1">
                    <div className="flex justify-between"><dt className="text-slate-600">매장 재고</dt>
                      <dd className="font-semibold text-slate-900 tabular-nums">{r.store === 'IN_STOCK' ? <span className="text-rose-600">{change(l.storeStock ?? 0, -n)}</span> : `${l.storeStock ?? 0} 그대로`}</dd></div>
                    <div className="flex justify-between"><dt className="text-slate-600">본사 재고</dt>
                      <dd className="font-semibold text-slate-900 tabular-nums">{r.backToHq === 'yes' ? <span className="text-indigo-700">{change(l.hqStock, n)}</span> : `${l.hqStock} 그대로`}</dd></div>
                  </dl>
                </>
              )}
            </li>
          );
        })}
      </ul>
      <button type="button" disabled={busy} onClick={submit} className={primary}>{busy ? '처리 중...' : '수량 확인하고 재고에 반영'}</button>
    </>
  );
}

/** 2단계. 확인한 품목의 부족분을 다시 보내거나 환불한다. 품목마다 나눠서 해도 된다 */
function SettleForm({ requestId, lines, resending, onDone }) {
  const open = lines.filter((l) => l.remainingShortQty > 0);
  const [mode, setMode] = useState(resending ? 'refund' : 'resend');
  const [qty, setQty] = useState(() => Object.fromEntries(open.map((l) => [l.orderDetailId, String(l.remainingShortQty)])));
  const [busy, setBusy] = useState(false);
  const resend = mode === 'resend';
  const amount = open.reduce((sum, l) => sum + l.unitPrice * (Number(qty[l.orderDetailId]) || 0), 0);

  const submit = async () => {
    const wrong = open.find((l) => !valid(qty[l.orderDetailId], l.remainingShortQty));
    if (wrong) { Toast.warning(`[${wrong.itemName}] 수량은 0 ~ ${wrong.remainingShortQty}개로 입력해 주세요.`); return; }
    const items = open.map((l) => ({ ...l, n: Number(qty[l.orderDetailId]) })).filter((l) => l.n > 0);
    if (items.length === 0) { Toast.warning('처리할 수량을 1개 이상 입력해 주세요.'); return; }
    const ok = await confirmDialog(resend ? '부족분을 다시 보낼까요?' : '예치금으로 환불할까요?', {
      title: resend ? '다시 보내기' : '예치금 환불',
      confirmLabel: resend ? '다시 보내기' : '환불하기',
      danger: false,
      details: [
        ...items.map((l) => ({ label: `${l.itemName} ${l.n}개`, value: resend ? `본사 재고 ${change(l.hqStock, -l.n)}` : won(l.unitPrice * l.n) })),
        !resend && { label: '환불 금액', value: won(amount), strong: true },
      ].filter(Boolean),
      notes: resend ? ['지금 본사 재고에서 빠지고, 매장이 수령 확인하면 매장 재고에 더해집니다.'] : ['매장 예치금에 바로 들어가며 되돌릴 수 없습니다.'],
    });
    if (!ok) return;
    setBusy(true);
    try {
      await (resend ? resendChangeRequest : refundChangeRequest)(requestId, items.map((l) => ({ orderDetailId: l.orderDetailId, quantity: l.n })));
      Toast.success(resend ? '다시 보냈습니다. 매장이 받으면 신고가 완료됩니다.' : `${won(amount)}을 예치금으로 환불했습니다.`);
      onDone();
    } catch (err) {
      if (isStaleDataError(err) || err?.resultCode === 'RESEND_IN_PROGRESS') onDone();
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <div role="group" aria-label="처리 방법" className="grid grid-cols-2 gap-2">
        {[['resend', '다시 보내기'], ['refund', '예치금 환불']].map(([k, label]) => (
          <button key={k} type="button" aria-pressed={mode === k} disabled={k === 'resend' && resending} onClick={() => setMode(k)}
            className={`py-2.5 text-sm rounded-lg border disabled:opacity-40 ${mode === k ? 'border-indigo-600 bg-indigo-50 text-indigo-700 font-semibold' : 'border-slate-300 text-slate-700 hover:bg-slate-50'}`}>
            {label}
          </button>
        ))}
      </div>
      {resending && <p className="text-sm text-slate-600">보내는 중인 물건을 매장이 받은 뒤에 또 보낼 수 있습니다.</p>}
      <ul className="divide-y divide-slate-100">
        {open.map((l) => (
          <li key={l.orderDetailId} className="py-3 space-y-2">
            <p className="text-sm font-semibold text-slate-900">{l.itemName}</p>
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs text-slate-500">
                남은 부족 {l.remainingShortQty}개<br />{resend ? `본사 재고 ${l.hqStock}개` : `단가 ${won(l.unitPrice)}`}
              </span>
              <QtyInput value={qty[l.orderDetailId] ?? '0'} max={l.remainingShortQty} label={`${l.itemName} ${resend ? '보낼' : '환불할'} 수량`}
                onChange={(v) => setQty((prev) => ({ ...prev, [l.orderDetailId]: v }))} />
            </div>
          </li>
        ))}
      </ul>
      {!resend && (
        <p className="flex items-baseline justify-between text-sm text-slate-700">환불 금액 <b className="text-lg text-slate-900 tabular-nums">{won(amount)}</b></p>
      )}
      <button type="button" disabled={busy} onClick={submit} className={primary}>
        {busy ? '처리 중...' : resend ? '본사 재고에서 다시 보내기' : '예치금으로 환불하기'}
      </button>
    </>
  );
}

/** 본사: 발주의 수량 부족·파손·오배송 신고를 재고·예치금과 함께 처리하는 칸 (요청 상세 오른쪽) */
export default function IssueSettlePanel({ detail, onDone }) {
  const { request, order, confirmed, wrong } = detail;
  const damaged = request.issueType === 'DAMAGED';
  const title = !order.receivedAt ? '수령 확인이 필요합니다' : confirmed ? '다시 보내기 · 환불' : damaged ? '파손 수량 확인' : wrong ? '오배송 확인' : '부족 수량 확인';
  // 품목을 고르지 않고 보낸 예전 신고는 발주의 모든 품목을 보여 주고 본사가 정한다
  const reported = order.lines.filter((l) => l.reportedQty != null);
  const confirmLines = reported.length > 0 ? reported : order.lines;
  const confirmedLines = order.lines.filter((l) => l.confirmedQty > 0);
  const waiting = confirmedLines.filter((l) => l.resendPendingQty > 0);
  const openLines = confirmedLines.some((l) => l.remainingShortQty > 0);
  const returning = confirmed && wrong?.items.some((w) => w.confirmedQty > 0 && w.restockedQty == null);

  return (
    <>
      {returning && <ReturnReceivePanel requestId={request.requestId} wrong={wrong} onDone={onDone} />}
      {(!confirmed || waiting.length > 0 || openLines) && (
        <section className="rounded-2xl border border-slate-200 bg-white p-5 space-y-4">
          <h3 className="text-base font-bold text-slate-900">{title}</h3>
          {!order.receivedAt ? (
            <MissingReceiptForm requestId={request.requestId} order={order} onDone={onDone} />
          ) : !confirmed ? (
            <ConfirmForm requestId={request.requestId} damaged={damaged} wrong={wrong} lines={confirmLines} onDone={onDone} />
          ) : (
            <>
              {waiting.length > 0 && (
                <p className="rounded-lg bg-sky-50 px-3 py-2 text-sm text-sky-900 break-keep">
                  {waiting.map((l) => `${l.itemName} ${l.resendPendingQty}개`).join(', ')}를 보냈습니다. 매장이 수령 확인하면 매장 재고에 더해집니다.
                </p>
              )}
              {openLines && (
                <SettleForm requestId={request.requestId} lines={confirmedLines} resending={Boolean(order.resendShippedAt)} onDone={onDone} />
              )}
            </>
          )}
        </section>
      )}
    </>
  );
}
