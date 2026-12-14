import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { getEmpStoreDeliveryDetail, getEmpStoreDeliveryList } from '../../api/deliveryEmpApi';
import { getOwnerDeliveryDetail, getOwnerDeliveryList } from '../../api/deliveryOwnerApi';
import { formatDateTime } from '../../utils/stockCount';

const field = 'border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40 bg-white text-sm';

/**
 * 배송 이상 신고: 어느 발주의 어떤 품목이 몇 개인지 고른다.
 * 발주가 정해져 있지 않으면(orderFixed = false) 최근에 출발한 배송에서 고르게 한다.
 * quantities: { orderDetailId: '2' } — 빈 값·0은 신고하지 않는 품목
 */
export default function IssueItemPicker({ role, orderId, orderFixed, onOrder, withItems, issueLabel, quantities, onQuantities, onNeedsReceipt }) {
  const [orders, setOrders] = useState([]);
  const [loaded, setLoaded] = useState({ orderId: null, lines: [] });
  const owner = role === 'owner';

  useEffect(() => {
    if (orderFixed) return;
    (owner ? getOwnerDeliveryList : getEmpStoreDeliveryList)({ page: 0, size: 20 })
      .then((d) => setOrders((d?.content || []).filter((o) => o.status !== 'READY')))
      .catch(() => {});
  }, [owner, orderFixed]);

  useEffect(() => {
    if (!orderId || !withItems) return undefined;
    let alive = true;
    (owner ? getOwnerDeliveryDetail : getEmpStoreDeliveryDetail)(orderId)
      .then((d) => { if (alive) setLoaded({ orderId, lines: d?.lines || [] }); })
      .catch(() => {});
    return () => { alive = false; };
  }, [owner, orderId, withItems]);

  const lines = loaded.orderId === orderId ? loaded.lines : [];
  // 처음 받기 전인 발주: 받은 수량이 정해져야 본사가 처리할 수 있어 수령 확인에서 함께 신고한다
  const picked = orders.find((o) => o.orderId === orderId);
  const needsReceipt = Boolean(withItems && picked?.receiptPending && !picked.receivedAt);
  useEffect(() => { onNeedsReceipt?.(needsReceipt); }, [needsReceipt, onNeedsReceipt]);

  return (
    <>
      {!orderFixed && (
        <div>
          <label htmlFor="cr-order" className="text-xs font-semibold text-slate-600">어느 발주인가요?</label>
          <select id="cr-order" value={orderId || ''} onChange={(e) => onOrder(Number(e.target.value) || null)} className={`${field} w-full mt-1 px-3 py-2.5`}>
            <option value="">{withItems ? '발주를 골라 주세요' : '고르지 않음'}</option>
            {orders.map((o) => (
              <option key={o.orderId} value={o.orderId}>
                #{o.orderId} {o.firstItemName || ''}{o.itemCount > 1 ? ` 외 ${o.itemCount - 1}개` : ''} · {formatDateTime(o.shippedAt)} 출발
              </option>
            ))}
          </select>
        </div>
      )}
      {needsReceipt && (
        <div className="rounded-xl border border-indigo-200 bg-indigo-50 p-3 space-y-2">
          <p className="text-sm text-slate-800 break-keep">아직 수령 확인하지 않은 발주입니다. 받은 수량을 확인하면서 덜 온 것·파손·오배송을 함께 신고할 수 있습니다.</p>
          <Link to={`/${role}/receipts/${orderId}`} className="block w-full py-2.5 text-center text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700">수령 확인하면서 신고하기</Link>
        </div>
      )}
      {withItems && orderId && !needsReceipt && (
        <fieldset>
          <legend className="text-xs font-semibold text-slate-600">{issueLabel} 품목과 수량 <span className="font-normal text-slate-500">(해당하는 품목만)</span></legend>
          <ul className="mt-1 max-h-56 overflow-y-auto rounded-xl border border-slate-200 divide-y divide-slate-100">
            {lines.length === 0 && <li className="px-3 py-3 text-sm text-slate-500">품목을 불러오는 중입니다.</li>}
            {lines.map((l) => {
              const value = quantities[l.orderDetailId] ?? '';
              return (
                <li key={l.orderDetailId} className={`flex items-center justify-between gap-3 px-3 py-2 ${Number(value) > 0 ? 'bg-indigo-50/50' : ''}`}>
                  <span className="min-w-0 text-sm text-slate-800">
                    <span className="block truncate">{l.itemName}</span>
                    <span className="block text-xs text-slate-500">발주 {l.orderedQty}{l.receivedQty != null ? ` · 받음 ${l.receivedQty}` : ''}</span>
                  </span>
                  <input type="number" inputMode="numeric" min="0" max={l.orderedQty} placeholder="0" value={value}
                    aria-label={`${l.itemName} ${issueLabel} 수량`}
                    onChange={(e) => onQuantities({ ...quantities, [l.orderDetailId]: e.target.value })}
                    className={`${field} shrink-0 w-20 px-2 py-2 text-right tabular-nums`} />
                </li>
              );
            })}
          </ul>
        </fieldset>
      )}
    </>
  );
}
