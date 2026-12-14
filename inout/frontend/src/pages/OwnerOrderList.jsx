import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { getOwnerOrders } from '../api/orderOwnerApi';
import EmptyState from '../components/common/EmptyState';
import Pagination from '../components/common/Pagination';
import PersonName from '../components/common/PersonName';
import Spinner from '../components/common/Spinner';
import DueDateText from '../components/order/DueDateText';
import { isOrderOpen, storeOrderStatus } from '../utils/orderStatus';

const PAGE_SIZE = 10;

// dot: 탭 글자 앞 상태 색 점 — 목록의 상태 배지와 같은 색 계열
const TABS = [
  { key: 'ALL', label: '전체' },
  { key: 'REQUESTED', label: '기안 승인 대기', dot: 'bg-amber-500' },
  { key: 'ORDERED', label: '본사 승인 대기', dot: 'bg-blue-500' },
  { key: 'APPROVED', label: '본사 승인 완료', dot: 'bg-emerald-500' },
  { key: 'PARTIAL', label: '부분 처리', dot: 'bg-amber-400' },
  { key: 'REJECTED', label: '반려', dot: 'bg-rose-500' },
  { key: 'CANCELLED', label: '취소', dot: 'bg-slate-400' },
];
const DEFAULT_TAB = 'REQUESTED';   // 점주가 가장 먼저 할 일

/** 점주 발주 조회 (/owner/orders). 줄 어디를 눌러도 발주 상세로 간다. 승인 요청·반려는 상세에서 한다 */
export default function OwnerOrderList() {
  const navigate = useNavigate();
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  // 탭과 쪽은 주소에 둔다: 상세를 보고 뒤로 와도 보던 목록 그대로다
  const [params, setParams] = useSearchParams();
  const tab = TABS.some((t) => t.key === params.get('status')) ? params.get('status') : DEFAULT_TAB;
  const page = Math.max(0, Math.floor(Number(params.get('page'))) || 0);
  const latest = useRef(0);   // 쪽을 빠르게 넘길 때 늦게 온 앞 쪽의 응답이 덮지 않게 한다
  const go = useCallback((key, pg, options) => setParams({ ...(key !== DEFAULT_TAB && { status: key }), ...(pg > 0 && { page: String(pg) }) }, options), [setParams]);

  const load = useCallback((key, pg) => {
    const seq = ++latest.current;
    setLoading(true);
    getOwnerOrders({ page: pg, size: PAGE_SIZE, status: key === 'ALL' ? undefined : key })
      .then((res) => {
        if (seq !== latest.current) return;
        // 마지막 기안을 처리해 이 쪽이 없어졌으면 마지막 쪽으로 간다
        if (pg > 0 && pg >= (res?.totalPages || 0)) { go(key, Math.max(0, (res?.totalPages || 0) - 1), { replace: true }); return; }
        setData({ content: res?.content || [], totalPages: res?.totalPages || 0, totalElements: res?.totalElements || 0 });
      })
      .catch(() => { if (seq === latest.current) setData({ content: [], totalPages: 0, totalElements: 0 }); })
      .finally(() => { if (seq === latest.current) setLoading(false); });
  }, [go]);

  useEffect(() => { load(tab, page); }, [load, tab, page]);

  const td = 'px-4 py-3.5 align-middle';
  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div>
        <h2 className="text-3xl font-normal text-slate-900">발주 조회</h2>
        <p className="mt-2 text-sm text-slate-600">
          줄을 누르면 발주 상세가 열립니다. 직원 기안은 상세에서 확인하고 본사에 승인을 요청해 주세요.
          {data.totalElements > 0 && <b className="ml-2 text-indigo-700">총 {data.totalElements.toLocaleString()}건</b>}
        </p>
      </div>

      <div role="tablist" aria-label="발주 상태" className="flex flex-wrap border-b border-slate-200">
        {TABS.map((t) => {
          const active = tab === t.key;
          return (
            <button key={t.key} type="button" role="tab" aria-selected={active} onClick={() => go(t.key, 0)}
              className={`relative flex items-center gap-1.5 px-4 py-3 text-[15px] transition-colors ${active ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900'}`}>
              {t.dot && <span className={`w-2 h-2 rounded-full ${t.dot}`} aria-hidden="true" />}
              {t.label}
              <span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${active ? 'opacity-100' : 'opacity-0'}`} />
            </button>
          );
        })}
      </div>

      {data.content.length === 0 ? (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm">
          {loading ? <div className="py-20 flex justify-center"><Spinner size="lg" /></div>
            : <EmptyState message={tab === 'REQUESTED' ? '확인할 직원 기안이 없습니다.' : '발주 내역이 없습니다.'} />}
        </div>
      ) : (
        <div aria-busy={loading} className={`space-y-4 transition-opacity ${loading ? 'opacity-50 pointer-events-none' : ''}`}>
          <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-x-auto">
            <table className="min-w-full">
              <thead className="bg-slate-50">
                <tr>
                  {['주문번호', '대표 품목', '신청자', '금액', '신청일시', '상태'].map((h) => (
                    <th key={h} className="px-4 py-3 text-left text-xs font-semibold text-slate-500 whitespace-nowrap">{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {data.content.map((o) => {
                  const badge = storeOrderStatus(o.status, 'owner');
                  const href = `/owner/orders/${o.orderRequestId}`;
                  return (
                    <tr key={o.orderRequestId} onClick={() => navigate(href)} className="cursor-pointer hover:bg-indigo-50/40 transition-colors">
                      <td className={td}>
                        <Link to={href} onClick={(e) => e.stopPropagation()} aria-label={`발주 #${o.orderRequestId} 상세`}
                          className="text-sm font-bold text-indigo-700 hover:underline underline-offset-4">#{o.orderRequestId}</Link>
                      </td>
                      <td className={`${td} min-w-[170px] text-sm font-semibold text-slate-800`}>
                        {o.representativeItemName}{o.itemCount > 1 && <span className="font-normal text-slate-500"> 외 {o.itemCount - 1}건</span>}
                      </td>
                      <td className={`${td} text-sm text-slate-700 whitespace-nowrap`}><PersonName name={o.employeeName} /></td>
                      <td className={`${td} text-sm font-semibold text-slate-900 tabular-nums whitespace-nowrap`}>{Number(o.totalPrice || 0).toLocaleString('ko-KR')}원</td>
                      <td className={`${td} text-xs text-slate-600 whitespace-nowrap`}>{o.requestDate ? new Date(o.requestDate).toLocaleString('ko-KR') : '-'}</td>
                      <td className={td}>
                        <span className={`inline-block px-2.5 py-1 rounded-full text-xs font-semibold whitespace-nowrap ${badge.cls}`}>{badge.label}</span>
                        <DueDateText date={o.deliveryDueDate} open={isOrderOpen(o.status)} inList />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <Pagination page={page} totalPages={data.totalPages} onPageChange={(p) => { go(tab, p); window.scrollTo({ top: 0, behavior: 'smooth' }); }} />
        </div>
      )}
    </div>
  );
}
