import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { getEmpStoreDeliveryList } from '../api/deliveryEmpApi';
import { getOwnerDeliveryList } from '../api/deliveryOwnerApi';
import EmptyState from '../components/common/EmptyState';
import Pagination from '../components/common/Pagination';
import Spinner from '../components/common/Spinner';
import ExpectedDateText from '../components/delivery/ExpectedDateText';
import DeliveryStatusBadge from '../components/delivery/DeliveryStatusBadge';
import DueDateText from '../components/order/DueDateText';
import { DELIVERY_STATUS, receiptStateOf } from '../utils/deliveryStatus';
import { formatDateTime } from '../utils/stockCount';

const PAGE_SIZE = 10;
const TABS = [null, 'READY', 'SHIPPING', 'COMPLETED'];

const VIEW = {
  emp: { fetchList: getEmpStoreDeliveryList, title: 'text-xl font-bold text-slate-800', desc: '줄을 누르면 무엇이 오는지, 어디까지 왔는지 볼 수 있습니다. 물건이 도착하면 [수령 확인하기]로 받은 수량을 확인해 주세요.' },
  owner: { fetchList: getOwnerDeliveryList, title: 'text-3xl font-normal text-slate-900', desc: '줄을 누르면 무엇이 오는지, 어디까지 왔는지 볼 수 있습니다. 도착한 물건은 [수령 확인]에서 받은 수량을 확인합니다.' },
};

const stay = (e) => e.stopPropagation();   // 줄 안의 버튼을 눌러도 상세로 넘어가지 않게

/**
 * 점주·직원 배송 조회 (/owner/deliveries, /emp/deliveries). 우리 매장으로 오는 배송 전체를 본다.
 * 본사 배송 관리와 같은 목록이지만 조회만 된다. 직원은 받을 수 있는 배송에서 바로 수령 확인으로 간다.
 */
export default function DeliveryStorePage({ role }) {
  const view = VIEW[role];
  const navigate = useNavigate();
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  // 탭과 쪽은 주소에 둔다: 상세를 보고 뒤로 와도 보던 목록 그대로다
  const [params, setParams] = useSearchParams();
  const status = DELIVERY_STATUS[params.get('status')] ? params.get('status') : null;
  const page = Math.max(0, Math.floor(Number(params.get('page'))) || 0);
  const latest = useRef(0);   // 쪽을 빠르게 넘길 때 늦게 온 앞 쪽의 응답이 덮지 않게 한다
  const go = (st, pg) => setParams({ ...(st && { status: st }), ...(pg > 0 && { page: String(pg) }) });

  const load = useCallback((st, pg) => {
    const seq = ++latest.current;
    setLoading(true);
    view.fetchList({ status: st || undefined, page: pg, size: PAGE_SIZE })
      .then((res) => { if (seq === latest.current) setData({ content: res?.content || [], totalPages: res?.totalPages || 0, totalElements: res?.totalElements || 0 }); })
      .catch(() => { if (seq === latest.current) setData({ content: [], totalPages: 0, totalElements: 0 }); })
      .finally(() => { if (seq === latest.current) setLoading(false); });
  }, [view]);

  useEffect(() => { load(status, page); }, [load, status, page]);

  const td = 'px-4 py-3.5 align-middle';
  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div>
        <h2 className={view.title}>배송 조회</h2>
        <p className="mt-1 text-sm text-slate-600">
          {view.desc}
          {data.totalElements > 0 && <b className="ml-2 text-indigo-700">총 {data.totalElements.toLocaleString()}건</b>}
        </p>
      </div>

      <div role="tablist" aria-label="배송 상태" className="flex flex-wrap border-b border-slate-200">
        {TABS.map((key) => {
          const active = status === key;
          return (
            <button key={String(key)} type="button" role="tab" aria-selected={active} onClick={() => go(key, 0)}
              className={`relative flex items-center gap-1.5 px-4 py-3 text-[15px] transition-colors ${active ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900'}`}>
              {key && <span className={`w-2 h-2 rounded-full ${DELIVERY_STATUS[key].dot}`} aria-hidden="true" />}
              {key ? DELIVERY_STATUS[key].label : '전체'}
              <span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${active ? 'opacity-100' : 'opacity-0'}`} />
            </button>
          );
        })}
      </div>

      {data.content.length === 0 ? (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm">
          {loading ? <div className="py-20 flex justify-center"><Spinner size="lg" /></div>
            : <EmptyState message={status ? `'${DELIVERY_STATUS[status].label}' 상태의 배송이 없습니다.` : '우리 매장으로 오는 배송이 없습니다.'} />}
        </div>
      ) : (
        <div aria-busy={loading} className={`space-y-4 transition-opacity ${loading ? 'opacity-50 pointer-events-none' : ''}`}>
          <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-x-auto">
            <table className="min-w-full">
              <thead className="bg-slate-50">
                <tr>
                  {['발주번호', '배송 품목', '상태', '운송장', '발송 / 완료', '수령'].map((h) => (
                    <th key={h} className="px-4 py-3 text-left text-xs font-semibold text-slate-500 whitespace-nowrap">{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {data.content.map((d) => {
                  const receipt = receiptStateOf(d);
                  return (
                    <tr key={d.deliveryId} onClick={() => navigate(`/${role}/deliveries/${d.orderId}`)} className="cursor-pointer hover:bg-indigo-50/40 transition-colors">
                      <td className={td}>
                        <Link to={`/${role}/deliveries/${d.orderId}`} onClick={stay} aria-label={`발주 #${d.orderId} 배송 상세`}
                          className="text-sm font-bold text-indigo-700 hover:underline underline-offset-4">#{d.orderId}</Link>
                      </td>
                      <td className={`${td} min-w-[180px]`}>
                        <p className="text-sm font-semibold text-slate-800">
                          {d.firstItemName || '품목 없음'}
                          {d.itemCount > 1 && <span className="font-normal text-slate-500"> 외 {d.itemCount - 1}개</span>}
                        </p>
                        <p className="mt-0.5 text-xs text-slate-500">받는 사람 {d.receiverName || '-'}</p>
                      </td>
                      <td className={td}>
                  <DeliveryStatusBadge status={d.status} />
                  <DueDateText date={d.deliveryDueDate} open={d.status !== 'COMPLETED'} inList />
                </td>
                      <td className={td}>
                        {d.trackingNumber ? (
                          <>
                            <span className="block text-sm font-mono text-slate-700">{d.trackingNumber}</span>
                            {d.carrier && <span className="text-xs text-slate-500">{d.carrier}</span>}
                          </>
                        ) : <span className="text-xs text-slate-400">발급 전</span>}
                      </td>
                      <td className={`${td} text-xs text-slate-600 whitespace-nowrap`}>
                        {d.shippedAt ? <>{formatDateTime(d.shippedAt)}<br />{d.deliveredAt ? formatDateTime(d.deliveredAt) : d.expectedDate ? <ExpectedDateText date={d.expectedDate} inList /> : <span className="text-slate-400">아직 완료 전</span>}</> : <span className="text-slate-400">발송 전</span>}
                      </td>
                      <td className={td}>
                        {role === 'emp' && d.receiptPending ? (
                          <Link to={`/emp/receipts/${d.orderId}`} onClick={stay}
                            className="inline-block px-3 py-1.5 text-xs font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 whitespace-nowrap">
                            {receipt.action}
                          </Link>
                        ) : (
                          <span className={`text-xs whitespace-nowrap ${receipt.cls}`}>{receipt.label}</span>
                        )}
                        {d.receivedAt && <span className="block mt-0.5 text-xs text-slate-500 whitespace-nowrap">{formatDateTime(d.receivedAt)}</span>}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <Pagination page={page} totalPages={data.totalPages} onPageChange={(p) => { go(status, p); window.scrollTo({ top: 0, behavior: 'smooth' }); }} />
        </div>
      )}
    </div>
  );
}
