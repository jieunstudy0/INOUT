import { useState, useEffect, useCallback } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { getDeliveryList } from '../api/deliveryApi';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import Pagination from '../components/common/Pagination';
import ExpectedDateText from '../components/delivery/ExpectedDateText';
import DeliveryStatusBadge from '../components/delivery/DeliveryStatusBadge';
import DueDateText from '../components/order/DueDateText';
import { CompleteDeliveryButton, WaybillForm } from '../components/delivery/ShippingActions';
import { DELIVERY_STATUS } from '../utils/deliveryStatus';
import { formatDateTime } from '../utils/stockCount';

const PAGE_SIZE = 10;

const TABS = [
  { key: null, label: '전체' },
  { key: 'READY', label: '배송 준비' },
  { key: 'SHIPPING', label: '배송 중' },
  { key: 'COMPLETED', label: '배송 완료' },
];

/**
 * 매장이 남긴 기록으로 가는 버튼: 수령 확인을 마쳤으면 [수령 확인], 이상 신고가 있으면 [이상 신고 N].
 */
function StoreRecordButtons({ del }) {
  const navigate = useNavigate();
  const hasReceipt = !!del.receivedAt;
  const issues = del.issueCount || 0;
  if (!hasReceipt && issues === 0) return null;
  return (
    <div className="flex flex-wrap gap-1.5 mt-1.5">
      {hasReceipt && (
        <button type="button" onClick={() => navigate(`/admin/receipts?orderId=${del.orderId}`)}
          title={`매장 수령 확인 ${new Date(del.receivedAt).toLocaleString('ko-KR')}`}
          className="px-2.5 py-1 text-[11px] font-semibold rounded-lg bg-indigo-50 text-indigo-700 border border-indigo-200 hover:bg-indigo-100 whitespace-nowrap">
          수령 확인
        </button>
      )}
      {issues > 0 && (
        <button type="button" onClick={() => navigate(`/admin/requests?category=DELIVERY_ISSUE&orderId=${del.orderId}`)}
          className={`px-2.5 py-1 text-[11px] font-semibold rounded-lg border whitespace-nowrap ${del.openIssueCount > 0
            ? 'bg-rose-50 text-rose-700 border-rose-200 hover:bg-rose-100'
            : 'bg-slate-50 text-slate-600 border-slate-200 hover:bg-slate-100'}`}>
          이상 신고 {issues}{del.openIssueCount > 0 ? ` · 미처리 ${del.openIssueCount}` : ''}
        </button>
      )}
    </div>
  );
}

/** 줄을 누르면 배송 상세로 간다. 줄 안의 입력칸·버튼은 그 일만 하고 화면을 옮기지 않는다 */
function DeliveryTable({ deliveries, onRefresh }) {
  const navigate = useNavigate();
  const open = (del) => navigate(`/admin/delivery/${del.orderId}`);
  const stay = (e) => e.stopPropagation();
  const td = 'px-4 py-3.5 align-middle';

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
      <div className="overflow-x-auto">
        <table className="min-w-full divide-y divide-slate-200">
          <thead className="bg-slate-50">
            <tr>
              {['발주번호', '배송 품목', '상태', '운송장', '발송 / 완료', '처리'].map((label) => (
                <th key={label} className="px-4 py-3 text-left text-xs font-semibold text-slate-500 whitespace-nowrap">{label}</th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100 bg-white">
            {deliveries.map((del) => (
              <tr key={del.deliveryId} onClick={() => open(del)} className="cursor-pointer hover:bg-indigo-50/40 transition-colors">
                <td className={td}>
                  <Link to={`/admin/delivery/${del.orderId}`} onClick={stay} aria-label={`발주 #${del.orderId} 배송 상세`}
                    className="text-sm font-bold text-indigo-700 hover:underline underline-offset-4">#{del.orderId}</Link>
                </td>
                <td className={`${td} min-w-[180px]`}>
                  <p className="text-sm font-semibold text-slate-800">
                    {del.firstItemName || '품목 없음'}
                    {del.itemCount > 1 && <span className="font-normal text-slate-500"> 외 {del.itemCount - 1}개</span>}
                  </p>
                  <p className="mt-0.5 text-xs text-slate-500">본사 → {del.toName}</p>
                </td>
                <td className={td}>
                  <DeliveryStatusBadge status={del.status} />
                  <DueDateText date={del.deliveryDueDate} open={del.status !== 'COMPLETED'} inList />
                </td>
                <td className={td}>
                  {del.status === 'READY' ? (
                    <div onClick={stay} className="w-fit cursor-default">
                      <WaybillForm key={del.trackingNumber || 'none'} deliveryId={del.deliveryId} orderId={del.orderId} trackingNumber={del.trackingNumber} onChanged={onRefresh} />
                    </div>
                  ) : del.trackingNumber ? (
                    <>
                      <span className="block text-sm font-mono text-slate-700">{del.trackingNumber}</span>
                      {del.carrier && <span className="text-xs text-slate-500">{del.carrier}</span>}
                    </>
                  ) : <span className="text-xs text-slate-400">-</span>}
                </td>
                <td className={`${td} text-xs text-slate-600 whitespace-nowrap`}>
                  {del.shippedAt ? <>{formatDateTime(del.shippedAt)}<br />{del.deliveredAt ? formatDateTime(del.deliveredAt) : del.expectedDate ? <ExpectedDateText date={del.expectedDate} inList /> : <span className="text-slate-400">아직 완료 전</span>}</> : <span className="text-slate-400">발송 전</span>}
                </td>
                <td className={td}>
                  <div onClick={stay} className="w-fit cursor-default">
                    {del.status === 'SHIPPING' && (
                      <CompleteDeliveryButton orderId={del.orderId} onChanged={onRefresh}
                        className="px-3 py-1.5 text-xs font-semibold rounded-lg bg-emerald-50 text-emerald-700 border border-emerald-200 hover:bg-emerald-100 whitespace-nowrap disabled:opacity-50" />
                    )}
                    <StoreRecordButtons del={del} />
                  </div>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

export default function DeliveryAdmPage() {
  const [deliveries, setDeliveries] = useState([]);
  const [loading, setLoading] = useState(true);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  // 탭·검색어·쪽은 주소에 둔다: 상세를 보고 뒤로 와도 보던 목록 그대로다
  const [params, setParams] = useSearchParams();
  const activeTab = DELIVERY_STATUS[params.get('status')] ? params.get('status') : null;
  const keyword = params.get('q') || '';
  const page = Math.max(0, Number(params.get('page')) || 0);
  const [searchInput, setSearchInput] = useState(keyword);
  const go = (next) => {
    const value = { status: activeTab, q: keyword, page: 0, ...next };
    setParams(Object.fromEntries(Object.entries(value).filter(([, v]) => v).map(([k, v]) => [k, String(v)])));
  };

  const load = useCallback((pg, status, kw) => {
    setLoading(true);
    getDeliveryList({ status: status || undefined, keyword: kw, page: pg, size: PAGE_SIZE })
      .then((data) => {
        setDeliveries(data.content || []);
        setTotalPages(data.totalPages || 0);
        setTotalElements(data.totalElements || 0);
      })
      .catch(() => { setDeliveries([]); })
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => { load(page, activeTab, keyword); }, [page, activeTab, keyword, load]);

  const handleTabChange = (key) => go({ status: key });
  const handleRefresh = () => { load(page, activeTab, keyword); };
  const handleSearch = (e) => { e.preventDefault(); go({ q: searchInput.trim() }); };
  const clearSearch = () => { setSearchInput(''); go({ q: '' }); };

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div className="flex items-start justify-between flex-wrap gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">배송 관리</h2>
          <p className="text-sm text-slate-500 mt-0.5">
            줄을 누르면 무엇을 보내는지, 어디까지 갔는지 볼 수 있습니다.
            {totalElements > 0 && (
              <span className="ml-2 text-indigo-600 font-semibold">총 {totalElements.toLocaleString()}건</span>
            )}
          </p>
        </div>
        <button
          type="button"
          onClick={handleRefresh}
          className="flex items-center gap-1.5 px-4 py-2 text-sm font-medium rounded-xl bg-white border border-slate-200 text-slate-600 hover:bg-slate-50 shadow-sm"
        >
          새로고침
        </button>
      </div>

      {/* 배송 상태 탭 — [매장 수정 요청]의 종류 탭과 같은 모양 (글자 + 아래 남색 줄). 상태 색 점은 그대로 */}
      <div role="tablist" aria-label="배송 상태" className="flex flex-wrap border-b border-slate-200">
        {TABS.map((tab) => {
          const isActive = activeTab === tab.key;
          const meta = tab.key ? DELIVERY_STATUS[tab.key] : null;
          return (
            <button
              key={String(tab.key)}
              type="button"
              role="tab"
              aria-selected={isActive}
              onClick={() => handleTabChange(tab.key)}
              className={`relative flex items-center gap-1.5 px-4 py-3 text-[15px] transition-colors ${
                isActive ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              {meta && <span className={`w-2 h-2 rounded-full ${meta.dot}`} />}
              {tab.label}
              <span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${isActive ? 'opacity-100' : 'opacity-0'}`} />
            </button>
          );
        })}
      </div>

      <form onSubmit={handleSearch} className="flex flex-wrap items-center gap-2 bg-white rounded-2xl border border-slate-200 shadow-sm p-3">
        <div className="relative flex-1 min-w-[240px]">
          <svg className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor" aria-hidden="true">
            <path strokeLinecap="round" strokeLinejoin="round" d="M21 21l-4.35-4.35M10.5 18a7.5 7.5 0 100-15 7.5 7.5 0 000 15z" />
          </svg>
          <input
            type="search"
            value={searchInput}
            onChange={(e) => setSearchInput(e.target.value)}
            placeholder="주문번호(#1907), 수령인, 운송장 번호, 연락처로 검색"
            aria-label="배송 검색"
            className="w-full pl-9 pr-3 py-2 text-sm border border-slate-200 rounded-xl bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-400/40 focus:border-indigo-400"
          />
        </div>
        <button type="submit" className="px-4 py-2 text-sm font-semibold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700">
          검색
        </button>
        {keyword && (
          <button type="button" onClick={clearSearch} className="px-3 py-2 text-sm font-medium rounded-xl border border-slate-200 text-slate-600 hover:bg-slate-50">
            검색 해제
          </button>
        )}
        {keyword && (
          <p className="w-full text-xs text-slate-500">
            '<span className="font-semibold text-slate-700">{keyword}</span>' 검색 결과
            {activeTab ? ` · ${DELIVERY_STATUS[activeTab]?.label}만` : ''} {totalElements.toLocaleString()}건
          </p>
        )}
      </form>

      {loading && (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm flex items-center justify-center py-20 gap-3 text-slate-400">
          <Spinner size="lg" /><span className="text-sm">배송 데이터를 불러오는 중...</span>
        </div>
      )}

      {!loading && deliveries.length === 0 && (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm">
          <EmptyState message={
            keyword
              ? `'${keyword}'에 맞는 배송이 없습니다. 주문번호·수령인·운송장 번호·연락처를 확인해 주세요.`
              : activeTab ? `'${DELIVERY_STATUS[activeTab]?.label}' 상태의 배송 내역이 없습니다.` : '처리할 배송 내역이 없습니다.'
          } />
        </div>
      )}

      {!loading && deliveries.length > 0 && (
        <DeliveryTable
          deliveries={deliveries}
          onRefresh={handleRefresh}
        />
      )}

      {!loading && totalPages > 1 && (
        <Pagination page={page} totalPages={totalPages} onPageChange={(p) => { go({ page: p }); window.scrollTo({ top: 0, behavior: 'smooth' }); }} />
      )}
    </div>
  );
}
