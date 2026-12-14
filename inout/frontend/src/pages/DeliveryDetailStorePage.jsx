import { useCallback, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { getEmpStoreDeliveryDetail } from '../api/deliveryEmpApi';
import { getOwnerDeliveryDetail } from '../api/deliveryOwnerApi';
import DeliveryDetailView from '../components/delivery/DeliveryDetailView';
import ChangeRequestForm from '../components/request/ChangeRequestForm';
import { receiptStateOf } from '../utils/deliveryStatus';

const linkBtn = 'block w-full py-2.5 text-center text-sm font-semibold rounded-lg border';

/** 지금 받을 수 있으면 그 발주의 수령 확인으로, 아니면 왜 못 받는지 알려 준다. 받은 뒤(또는 14일이 지난 뒤)에 찾은 문제는 여기서 신고한다 */
function ReceiptActions({ d, base, onReport }) {
  const state = receiptStateOf(d);
  return (
    <div className="space-y-2">
      <p className="text-sm text-slate-600">{state.guide}</p>
      {d.receiptPending ? (
        <Link to={`${base}/receipts/${d.orderId}`} className={`${linkBtn} border-indigo-600 bg-indigo-600 text-white hover:bg-indigo-700`}>{state.action}</Link>
      ) : (
        <Link to={`${base}/receipts`} className={`${linkBtn} border-slate-300 text-slate-700 hover:bg-slate-50`}>수령 확인 목록으로</Link>
      )}
      {d.status !== 'READY' && (d.receivedAt || !d.receiptPending) && (
        <button type="button" onClick={onReport} className={`${linkBtn} border-rose-300 text-rose-700 hover:bg-rose-50`}>파손·부족 등 이상 신고</button>
      )}
    </div>
  );
}

/**
 * 점주·직원 [배송 조회 › 배송 상세] (/owner/deliveries/:orderId, /emp/deliveries/:orderId).
 * 본사 배송 상세와 같은 모양이지만 조회만 된다. 운송장·발송·배송 완료는 본사가 하고, 받은 수량은 [수령 확인]에서 적는다.
 */
export default function DeliveryDetailStorePage({ role }) {
  const { orderId } = useParams();
  const fetchDetail = useCallback(() => (role === 'owner' ? getOwnerDeliveryDetail : getEmpStoreDeliveryDetail)(orderId), [role, orderId]);
  const base = `/${role}`;
  const [reload, setReload] = useState(null); // 신고 창을 열면 { done: 다시 불러오기 }

  return (
    <>
    <DeliveryDetailView fetchDetail={fetchDetail} backTo={`${base}/deliveries`} viewer="store"
      itemHref={role === 'emp' ? (l) => `/emp/stocks/${l.itemId}` : undefined}
      actions={(d, load) => <ReceiptActions d={d} base={base} onReport={() => setReload({ done: load })} />} />
    {reload && (
      <ChangeRequestForm role={role} preset={{ category: 'DELIVERY_ISSUE', refType: 'ORDER', refId: Number(orderId), refLabel: `발주 #${orderId}` }}
        onDone={reload.done} onClose={() => setReload(null)} />
    )}
    </>
  );
}
