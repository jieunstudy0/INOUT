import { useEffect, useState } from 'react';
import { trackDelivery } from '../../api/deliveryApi';
import { formatDateTime } from '../../utils/stockCount';
import Spinner from '../common/Spinner';

/**
 * 택배 이동 내역 (GET /api/deliveries/tracking). 배송 조회 창과 배송 상세가 함께 쓴다.
 * 운송장이나 refreshKey가 바뀌면 다시 불러온다 (발송·배송 완료 뒤 새 단계가 보이게).
 */
export default function TrackingTimeline({ carrier, trackingNumber, refreshKey = '' }) {
  const [state, setState] = useState({ key: null, data: null, error: '' });
  const key = `${carrier}|${trackingNumber}|${refreshKey}`;

  useEffect(() => {
    if (!trackingNumber) return undefined;
    let cancelled = false;
    trackDelivery({ carrier, trackingNumber })
      .then((data) => { if (!cancelled) setState({ key, data, error: '' }); })
      .catch((err) => { if (!cancelled) setState({ key, data: null, error: err?.message || '배송 조회에 실패했습니다.' }); });
    return () => { cancelled = true; };
  }, [key, carrier, trackingNumber]);

  if (state.key !== key) {
    return (
      <div className="flex items-center justify-center py-10 gap-3 text-slate-400">
        <Spinner size="lg" /><p className="text-sm">배송 정보를 조회하는 중...</p>
      </div>
    );
  }
  if (state.error) return <p className="text-sm text-rose-600 text-center py-8">{state.error}</p>;

  const { currentStatus, mockFallback, events = [] } = state.data || {};
  return (
    <>
      <div className="flex items-center justify-between mb-5 gap-2 flex-wrap">
        <span className="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold bg-emerald-50 text-emerald-700 border border-emerald-200">
          {currentStatus || '조회 완료'}
        </span>
        {mockFallback && (
          <span className="text-[11px] font-medium text-amber-700 bg-amber-50 border border-amber-200 px-2 py-0.5 rounded-full">
            시연용 이동 내역
          </span>
        )}
      </div>
      {events.length === 0 ? (
        <p className="text-sm text-slate-500">아직 발송하지 않아 이동 내역이 없습니다.</p>
      ) : (
        <ol className="relative border-l-2 border-indigo-100 ml-1.5 space-y-5">
          {events.map((ev, idx) => (
            <li key={`${ev.time}-${idx}`} className="relative pl-5">
              <span className="absolute -left-[7px] top-1 w-3 h-3 rounded-full bg-indigo-500 ring-4 ring-white" />
              <p className="text-xs text-slate-500">{formatDateTime(ev.time)}</p>
              <p className="text-sm font-bold text-slate-800 mt-0.5">{ev.status}</p>
              <p className="text-xs text-slate-600 mt-0.5">{ev.location}</p>
              {ev.description && <p className="text-xs text-slate-500 mt-1">{ev.description}</p>}
            </li>
          ))}
        </ol>
      )}
    </>
  );
}
