import { useCallback } from 'react';
import { Link, useParams } from 'react-router-dom';
import { getDeliveryDetail } from '../api/deliveryApi';
import DeliveryDetailView from '../components/delivery/DeliveryDetailView';
import { CompleteDeliveryButton, ExpectedDateForm, WaybillForm } from '../components/delivery/ShippingActions';

const linkBtn = 'block w-full py-2.5 text-center text-sm font-semibold rounded-lg border';

/** 본사만 할 수 있는 일: 운송장·발송·배송 완료, 매장이 남긴 기록 보기 */
function HqActions({ d, onChanged }) {
  return (
    <>
      {d.status === 'READY' && <WaybillForm wide deliveryId={d.deliveryId} orderId={d.orderId} trackingNumber={d.trackingNumber} onChanged={onChanged} />}
      {d.status === 'SHIPPING' && <ExpectedDateForm key={d.expectedDate || 'none'} orderId={d.orderId} expectedDate={d.expectedDate} onChanged={onChanged} />}
      {d.status === 'SHIPPING' && (
        <CompleteDeliveryButton orderId={d.orderId} onChanged={onChanged}
          className={`${linkBtn} border-indigo-600 bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50`} />
      )}
      {d.receivedAt && <Link to={`/admin/receipts?orderId=${d.orderId}`} className={`${linkBtn} border-slate-300 text-slate-700 hover:bg-slate-50`}>수령 확인 보기</Link>}
      {d.issueCount > 0 && (
        <Link to={`/admin/requests?category=DELIVERY_ISSUE&orderId=${d.orderId}`}
          className={`${linkBtn} ${d.openIssueCount > 0 ? 'border-rose-300 text-rose-700 hover:bg-rose-50' : 'border-slate-300 text-slate-700 hover:bg-slate-50'}`}>
          이상 신고 {d.issueCount}건{d.openIssueCount > 0 ? ` · 미처리 ${d.openIssueCount}` : ''}
        </Link>
      )}
    </>
  );
}

/** 본사 [배송 관리 › 배송 상세] (/admin/delivery/:orderId) */
export default function DeliveryDetailAdmPage() {
  const { orderId } = useParams();
  const fetchDetail = useCallback(() => getDeliveryDetail(orderId), [orderId]);

  return (
    <DeliveryDetailView fetchDetail={fetchDetail} backTo="/admin/delivery" viewer="hq"
      itemHref={(l) => `/admin/stock/${l.itemId}`}
      orderLink={(d) => <Link to={`/admin/orders/${d.orderId}`} className="shrink-0 px-4 py-2 text-sm font-semibold rounded-full border border-indigo-600 text-indigo-700 hover:bg-indigo-50">발주 상세 보기</Link>}
      actions={(d, reload) => <HqActions d={d} onChanged={reload} />} />
  );
}
