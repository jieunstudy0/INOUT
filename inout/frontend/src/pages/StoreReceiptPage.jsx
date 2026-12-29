import { useEffect, useState } from 'react';
import { Link, Navigate, useSearchParams } from 'react-router-dom';
import { getPendingReceipts } from '../api/storeStockApi';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import ExpectedDateText from '../components/delivery/ExpectedDateText';
import AuthImage from '../components/common/AuthImage';
import { formatDateTime } from '../utils/stockCount';
import { DEFAULT_ITEM_IMAGE } from '../utils/images';

const thumb = 'w-11 h-11 rounded-[10px] ring-2 ring-white object-cover bg-slate-50 border border-slate-200';

/**
 * 배송 수령 확인 목록 (직원·점주 공용, role = 'emp' | 'owner').
 * 도착했거나 오고 있는 배송만 보여 준다. 수량 확인과 이상 신고는 누르면 열리는 상세(StoreReceiptDetailPage)에서 한다.
 */
export default function StoreReceiptPage({ role = 'emp' }) {
  const [receipts, setReceipts] = useState(null);
  // 예전 알림 링크(?orderId=)는 그 발주의 상세로 보낸다
  const [searchParams] = useSearchParams();
  const orderId = Number(searchParams.get('orderId')) || null;

  useEffect(() => {
    getPendingReceipts(role).then((data) => setReceipts(data || [])).catch(() => setReceipts([]));
  }, [role]);

  if (orderId) return <Navigate to={`/${role}/receipts/${orderId}`} replace />;

  return (
    <div className="space-y-4 max-w-3xl mx-auto">
      <div>
        <h2 className="text-xl font-bold text-slate-800">배송 수령 확인</h2>
        <p className="text-sm text-slate-500 mt-0.5 break-keep">받은 배송을 눌러 수량을 확인해 주세요. 덜 왔거나 파손된 것, 잘못 온 상품도 그 자리에서 신고할 수 있습니다.</p>
      </div>

      {!receipts ? (
        <div className="flex justify-center py-20"><Spinner size="lg" /></div>
      ) : receipts.length === 0 ? (
        <EmptyState message="수령 확인할 배송이 없습니다." />
      ) : (
        <ul className="space-y-3">
          {receipts.map((r) => (
            <li key={r.orderId}>
              <Link to={`/${role}/receipts/${r.orderId}`}
                className="px-4 py-3 flex items-center justify-between gap-3 bg-white rounded-2xl border border-slate-200 shadow-sm hover:border-indigo-300">
                {/* 무엇이 왔는지 들어가기 전에도 사진으로 알아볼 수 있게 앞 3개를 겹쳐 보여 준다 */}
                <span className="flex -space-x-3 shrink-0" aria-hidden="true">
                  {r.lines.slice(0, 3).map((l) => (
                    <AuthImage key={l.orderDetailId} src={l.imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt="" loading="lazy" className={thumb} />
                  ))}
                  {r.lines.length > 3 && (
                    <span className="w-11 h-11 rounded-[10px] ring-2 ring-white bg-slate-100 text-xs text-slate-600 flex items-center justify-center">+{r.lines.length - 3}</span>
                  )}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="text-sm font-bold text-slate-800 flex items-center gap-1.5 flex-wrap">
                    발주 #{r.orderId}{r.resend ? ' 보충분' : ''} · {r.lines.length}품목
                    {r.resend && <span className="px-1.5 py-0.5 text-[10px] font-semibold rounded-[8px] bg-sky-50 text-sky-700 border border-sky-200">본사 보충 발송</span>}
                  </span>
                  <span className="block text-xs text-slate-500 mt-0.5 truncate">
                    {r.resend
                      ? `본사가 다시 보냈습니다 · 출발 ${formatDateTime(r.shippedAt)}`
                      : `${r.deliveryStatus === 'SHIPPING' ? '배송 중' : '배송 완료'}${r.carrier ? ` · ${r.carrier}` : ''}${r.trackingNumber ? ` ${r.trackingNumber}` : ''} · 출발 ${formatDateTime(r.shippedAt)}`}
                  </span>
                  {r.deliveryStatus === 'SHIPPING' && r.expectedDate && <span className="block text-xs mt-0.5"><ExpectedDateText date={r.expectedDate} /></span>}
                </span>
                <span className="shrink-0 px-3 py-1.5 text-xs font-semibold rounded-lg bg-indigo-50 text-indigo-700">수령 확인</span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
