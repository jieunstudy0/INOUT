import { Link } from 'react-router-dom';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';
import { storeOrderStatus } from '../../utils/orderStatus';
import { formatDateTime } from '../../utils/stockCount';

const senderOf = (o) => `${o.requesterName} ${o.byOwner ? '점주' : '직원'}`;

/**
 * 같은 매장 사람이 이미 보낸 발주와 겹칠 때의 안내 창.
 * 막지는 않는다. 정말 더 필요할 수 있어 빼기 / 그래도 신청하기를 직원이 고른다.
 */
export default function OrderOverlapModal({ overlaps, busy, onClose, onKeep, onRemove }) {
  const same = overlaps.find((o) => o.sameOrder);
  const main = same || overlaps[0];
  const others = new Set(overlaps.map(senderOf)).size - 1;
  const who = !same && others > 0 ? `${senderOf(main)} 외 ${others}명이` : `${senderOf(main)}${main.byOwner ? '가' : '이'}`;

  return (
    <ModalFrame title={same ? '똑같은 발주가 이미 있습니다' : '이미 발주한 상품이 있습니다'}
      subtitle={same ? `${who} 같은 상품을 같은 수량으로 보냈습니다.` : `${who} 보낸 발주에 같은 상품이 있습니다.`}
      onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onKeep} onConfirm={onRemove} busy={busy} cancelLabel="그래도 신청하기" confirmLabel="겹치는 상품 빼기" />}>
      {overlaps.map((o) => (
        <section key={o.orderId} className="rounded-xl border border-slate-200 overflow-hidden">
          <div className="flex items-start justify-between gap-3 px-4 py-3 bg-slate-50">
            <div className="min-w-0 text-sm">
              <p className="font-semibold text-slate-900">{senderOf(o)}</p>
              <p className="mt-0.5 text-xs text-slate-500 break-keep">{formatDateTime(o.requestDate)} · {storeOrderStatus(o.status, 'emp').label}</p>
            </div>
            <Link to={`/emp/orders/${o.orderId}`} className="shrink-0 text-sm font-semibold text-indigo-600 underline underline-offset-4">발주 #{o.orderId}</Link>
          </div>
          <table className="w-full text-sm">
            <thead className="text-xs text-slate-500">
              <tr>
                <th className="px-4 py-2 text-left font-semibold">겹치는 상품</th>
                <th className="px-2 py-2 text-right font-semibold">이미 보냄</th>
                <th className="px-4 py-2 text-right font-semibold">내 수량</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 border-t border-slate-100">
              {o.lines.map((l) => (
                <tr key={l.itemId}>
                  <td className="px-4 py-2.5 text-slate-900 break-keep">{l.itemName}</td>
                  <td className="px-2 py-2.5 text-right tabular-nums font-semibold text-slate-900">{l.sentQuantity}개</td>
                  <td className="px-4 py-2.5 text-right tabular-nums text-slate-700">{l.myQuantity}개</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      ))}
      <ModalNotes notes={['그래도 신청하면 이미 보낸 발주와 별개로 하나 더 올라갑니다.']} />
    </ModalFrame>
  );
}
