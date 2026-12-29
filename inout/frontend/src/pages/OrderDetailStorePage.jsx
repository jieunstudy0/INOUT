import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { getEmpStoreDeliveryDetail } from '../api/deliveryEmpApi';
import { getOwnerDeliveryDetail } from '../api/deliveryOwnerApi';
import { getEmpOrderDetail } from '../api/orderEmpApi';
import { getOwnerOrderDetail } from '../api/orderOwnerApi';
import BackButton from '../components/common/BackButton';
import EmptyState from '../components/common/EmptyState';
import PersonName from '../components/common/PersonName';
import Spinner from '../components/common/Spinner';
import DeliveryStatusBadge from '../components/delivery/DeliveryStatusBadge';
import DueDateText from '../components/order/DueDateText';
import ItemDecisionNote from '../components/order/ItemDecisionNote';
import OrderDetailLayout from '../components/order/OrderDetailLayout';
import OwnerDraftActions from '../components/order/OwnerDraftActions';
import { isOrderOpen, storeOrderStatus } from '../utils/orderStatus';

const API = {
  emp: { order: getEmpOrderDetail, delivery: getEmpStoreDeliveryDetail },
  owner: { order: getOwnerOrderDetail, delivery: getOwnerDeliveryDetail },
};
const HAS_DELIVERY = ['APPROVED', 'COMPLETED', 'PARTIAL'];   // 배송은 본사 승인 뒤에만 생긴다
const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;
const dateTime = (v) => (v ? new Date(v).toLocaleString('ko-KR') : '-');

function noticeOf(status, role, hasDelivery, rejectedByOwner) {
  switch (status) {
    case 'REQUESTED':
      return role === 'owner'
        ? '직원이 올린 기안입니다. 수량과 배송 요청 기한을 확인한 뒤 본사에 승인을 요청하거나, 사유를 적어 반려해 주세요.'
        : '점주의 승인을 기다리고 있습니다. 점주가 결제하면 본사 승인 대기로 넘어갑니다.';
    case 'ORDERED':
    case 'PAID':
      return '점주가 결제해 본사의 승인을 기다리고 있습니다.';
    case 'APPROVED':
    case 'COMPLETED':
      return '본사가 승인한 발주입니다. [배송 · 운송장]에서 어디까지 왔는지 볼 수 있습니다.';
    case 'PARTIAL':
      return hasDelivery ? '본사가 일부 품목만 승인했습니다. 반려된 품목과 사유는 아래에서 확인해 주세요.' : '본사가 품목별로 확인하고 있습니다. 모두 정해지면 배송이 준비됩니다.';
    case 'REJECTED':
      return rejectedByOwner ? '점주가 반려한 기안입니다. 결제하기 전이라 예치금은 그대로입니다.' : '본사가 반려한 발주입니다. 결제한 예치금은 환불되었습니다.';
    case 'CANCELLED':
      return '취소된 발주입니다.';
    default:
      return null;
  }
}

/** 신청 품목 표. onLine이 있으면(점주가 기안을 확인할 때) 수량을 고치고 품목을 뺄 수 있다. decidedBy: 품목을 처리한 쪽, 없으면 처리 결과를 숨긴다 */
function ItemTable({ lines, onLine, decidedBy }) {
  const td = 'px-5 py-4 text-sm align-top';
  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
      <div className="px-5 py-4 border-b border-slate-200">
        <h3 className="text-lg font-bold text-slate-800">신청 품목 내역</h3>
        {onLine && <p className="mt-0.5 text-sm text-slate-500">수량을 고치거나 필요 없는 품목을 뺄 수 있습니다. 고친 내용은 본사에 승인을 요청할 때 저장됩니다.</p>}
      </div>
      <div className="overflow-x-auto">
        <table className="min-w-full divide-y divide-slate-100">
          <thead className="bg-slate-50">
            <tr>
              {['상품명', '수량', '단가', '소계', ...(onLine ? [''] : [])].map((h) => (
                <th key={h} className="px-5 py-3 text-left text-xs font-semibold text-slate-500 whitespace-nowrap">{h}</th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {lines.map((l) => (
              <tr key={l.orderDetailId} className={l.removed ? 'bg-slate-50' : ''}>
                <td className={`${td} min-w-[170px] font-medium ${l.removed ? 'text-slate-400 line-through' : 'text-slate-800'}`}>
                  {l.itemName}{decidedBy && <ItemDecisionNote status={l.status} reason={l.processReason} by={decidedBy} />}
                </td>
                <td className={`${td} text-slate-700 whitespace-nowrap`}>
                  {onLine && !l.removed ? (
                    <div className="inline-flex items-center rounded-lg border border-slate-300 overflow-hidden">
                      <button type="button" aria-label={`${l.itemName} 하나 줄이기`} disabled={l.quantity <= 1} onClick={() => onLine(l, { quantity: l.quantity - 1 })}
                        className="w-9 h-9 text-slate-600 hover:bg-slate-50 disabled:opacity-30">−</button>
                      <input type="text" inputMode="numeric" aria-label={`${l.itemName} 수량`} value={l.quantity}
                        onChange={(e) => onLine(l, { quantity: Math.max(1, Math.min(99999, Number(e.target.value.replace(/\D/g, '')) || 1)) })}
                        className="w-14 h-9 text-center font-semibold text-slate-900 focus:outline-none focus:bg-indigo-50" />
                      <button type="button" aria-label={`${l.itemName} 하나 늘리기`} onClick={() => onLine(l, { quantity: l.quantity + 1 })}
                        className="w-9 h-9 text-slate-600 hover:bg-slate-50">+</button>
                    </div>
                  ) : l.quantity.toLocaleString()}
                  {l.quantity !== l.requested && !l.removed && <span className="block mt-1 text-xs text-amber-700">신청 {l.requested.toLocaleString()}개</span>}
                </td>
                <td className={`${td} text-slate-600 whitespace-nowrap`}>{won(l.priceSnapshot)}</td>
                <td className={`${td} font-semibold whitespace-nowrap ${l.removed ? 'text-slate-400' : 'text-slate-800'}`}>{won(l.removed ? 0 : l.priceSnapshot * l.quantity)}</td>
                {onLine && (
                  <td className={`${td} text-right`}>
                    <button type="button" onClick={() => onLine(l, { removed: !l.removed })} aria-label={`${l.itemName} ${l.removed ? '다시 넣기' : '빼기'}`}
                      className={`px-3 py-1.5 text-xs font-semibold rounded-lg border whitespace-nowrap ${l.removed ? 'border-indigo-200 text-indigo-700 hover:bg-indigo-50' : 'border-slate-300 text-slate-600 hover:bg-slate-50'}`}>
                      {l.removed ? '다시 넣기' : '빼기'}
                    </button>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

function DeliveryPanel({ delivery, role, orderId }) {
  if (!delivery) {
    return <p className="rounded-2xl border border-slate-200 bg-white px-6 py-10 text-center text-sm text-slate-500">배송은 본사가 승인한 뒤에 만들어집니다.</p>;
  }
  return (
    <div className="flex items-center justify-between flex-wrap gap-4 rounded-2xl border border-slate-200 bg-white shadow-sm px-5 py-5">
      <div className="space-y-2">
        <DeliveryStatusBadge status={delivery.status} />
        <p className="text-sm text-slate-700">
          {delivery.trackingNumber ? <>{delivery.carrier || 'CJ대한통운'} · <span className="font-mono text-slate-900">{delivery.trackingNumber}</span></> : '본사가 운송장을 준비하고 있습니다.'}
        </p>
      </div>
      <Link to={`/${role}/deliveries/${orderId}`} className="px-5 py-2.5 text-sm font-semibold rounded-full border border-indigo-600 text-indigo-700 hover:bg-indigo-50">배송 상세 보기</Link>
    </div>
  );
}

/**
 * 점주·직원 발주 상세 (/owner/orders/:orderId, /emp/orders/:orderId). 본사 발주 상세와 같은 모양이다.
 * 직원은 조회만 한다. 점주는 직원 기안일 때만 수량·기한을 고쳐 본사에 승인을 요청하거나 반려한다.
 */
export default function OrderDetailStorePage({ role }) {
  const { orderId } = useParams();
  const [d, setD] = useState(null);
  const [lines, setLines] = useState([]);
  const [failed, setFailed] = useState(false);
  const [delivery, setDelivery] = useState(null);
  const [tab, setTab] = useState('items');
  const backTo = `/${role}/orders`;

  const load = useCallback(() => API[role].order(orderId)
    .then((data) => {
      setD(data);
      setLines((data.items || []).map((i) => ({ ...i, requested: i.quantity, removed: false })));
      setFailed(false);
      return HAS_DELIVERY.includes(data.status) ? API[role].delivery(orderId, { silent: true }).then(setDelivery).catch(() => setDelivery(null)) : setDelivery(null);
    })
    .catch(() => setFailed(true)), [role, orderId]);
  useEffect(() => { load(); }, [load]);

  if (failed || !d) {
    return (
      <div className="max-w-6xl mx-auto space-y-4">
        <BackButton to={backTo} history />
        {failed ? <div className="rounded-2xl border border-slate-200 bg-white"><EmptyState message="발주 정보를 찾을 수 없습니다." /></div>
          : <div className="py-20 flex justify-center"><Spinner size="lg" /></div>}
      </div>
    );
  }

  const editing = role === 'owner' && d.status === 'REQUESTED';
  const kept = lines.filter((l) => !l.removed);
  const total = editing ? kept.reduce((sum, l) => sum + l.priceSnapshot * l.quantity, 0) : d.totalPrice;
  const countBy = (s) => lines.filter((l) => l.status === s).length;
  const decided = isOrderOpen(d.status) && d.status !== 'REQUESTED' ? `승인 ${countBy('APPROVED')} · 반려 ${countBy('REJECTED')} · 대기 ${countBy('DELAYED')} · 처리 전 ${countBy('WAITING')}`
    : HAS_DELIVERY.includes(d.status) ? `승인 ${countBy('APPROVED')}${countBy('REJECTED') ? ` · 반려 ${countBy('REJECTED')}` : ''}` : null;
  // 취소한 발주의 품목도 REJECTED로 저장되지만 반려한 것은 아니라 처리 결과를 보이지 않는다
  const decidedBy = d.status === 'CANCELLED' ? null : d.rejectedByOwner ? '점주' : '본사';
  const badge = storeOrderStatus(d.status, role);
  const first = (kept[0] || lines[0])?.itemName || '-';
  const dueText = d.deliveryDueDate ? <DueDateText date={d.deliveryDueDate} open={isOrderOpen(d.status) || (!!delivery && delivery.status !== 'COMPLETED')} /> : '정하지 않음';

  return (
    <OrderDetailLayout backTo={backTo} orderId={d.orderRequestId} storeName={d.storeName} amount={total}
      badge={<span className={`px-3 py-1 rounded-full text-xs font-semibold ${badge.cls}`}>{badge.label}</span>}
      notice={noticeOf(d.status, role, !!delivery, d.rejectedByOwner)}
      infoRows={[
        { label: '주문번호', value: `#${d.orderRequestId}` },
        { label: '신청자', value: <PersonName name={d.employeeName} /> },
        { label: '신청일시', value: dateTime(d.requestDate) },
        { label: '배송 요청 기한', value: dueText },
        d.processedByName && { label: '확인한 점주', value: <PersonName name={d.processedByName} /> },
        d.receiverName && { label: '받는 사람', value: `${d.receiverName}${d.receiverPhone ? ` · ${d.receiverPhone}` : ''}` },
        d.destinationAddress && { label: '받는 곳', value: d.destinationAddress },
        d.rejectReason && { label: d.status === 'CANCELLED' ? '취소 사유' : '반려 사유', value: <span className="text-rose-700">{d.rejectReason}</span> },
      ]}
      itemsTitle={`${first}${(editing ? kept : lines).length > 1 ? ` 외 ${(editing ? kept : lines).length - 1}건` : ''}`}
      summary={[
        { label: '품목 수', value: `${editing ? kept.length : lines.length}개` },
        decided && { label: '품목 상태', value: decided },
        editing && total !== d.totalPrice && { label: '직원이 신청한 금액', value: won(d.totalPrice) },
      ]}
      amountLabel={d.status === 'REQUESTED' ? '결제할 금액' : d.status === 'CANCELLED' || d.status === 'REJECTED' ? '발주 금액' : '결제 금액'}
      actions={editing && <OwnerDraftActions orderId={d.orderRequestId} employeeName={d.employeeName} initialDueDate={d.deliveryDueDate} lines={kept} total={total} onChanged={load} />}
      tab={tab} onTabChange={setTab} itemCount={lines.length}>
      {tab === 'items'
        ? <ItemTable lines={lines} decidedBy={decidedBy} onLine={editing ? (line, patch) => setLines((prev) => prev.map((l) => (l.orderDetailId === line.orderDetailId ? { ...l, ...patch } : l))) : undefined} />
        : <DeliveryPanel delivery={delivery} role={role} orderId={d.orderRequestId} />}
    </OrderDetailLayout>
  );
}
