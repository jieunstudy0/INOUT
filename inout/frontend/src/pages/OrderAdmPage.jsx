import { useState, useEffect, useCallback, useRef } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { getStoreOrderPage, bulkApprove } from '../api/orderAdmApi';
import { getDashboardSummary } from '../api/dashboardApi';
import { Toast } from '../utils/toast';
import { isStaleDataError } from '../utils/resultCodes';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import ListSearch from '../components/common/ListSearch';
import Pagination from '../components/common/Pagination';
import PersonName from '../components/common/PersonName';
import DueDateText from '../components/order/DueDateText';
import client from '../api/apiClient';
import { isOrderOpen } from '../utils/orderStatus';
import { confirmDialog } from '../utils/dialog';

/** [발주·배송 › 발주 관리] — 매장이 점주 결제로 올린 발주의 최종 승인·반려. 본사가 공장·협력사에 낸 입고 요청은 [상품·재고 › 입고]에서 따로 본다 */
const TABS = [
  { key: 'ALL',      label: '전체',          statuses: [] },
  { key: 'ORDERED',  label: '본사 승인 대기', statuses: ['ORDERED'] },
  { key: 'APPROVED', label: '최종 승인',     statuses: ['APPROVED'] },
  { key: 'PARTIAL',  label: '부분 처리',     statuses: ['PARTIAL'] },
  { key: 'CLOSED',   label: '취소/반려',     statuses: ['REJECTED', 'CANCELLED'] },
];

const PAGE_SIZE = 10;

const ORDER_STATUS_MAP = {
  ORDERED:   { label: '본사 승인 대기', cls: 'bg-blue-100 text-blue-700'      },
  APPROVED:  { label: '최종 승인',   cls: 'bg-emerald-100 text-emerald-700'   },
  PAID:      { label: '본사 승인 대기', cls: 'bg-blue-100 text-blue-700'      },
  PARTIAL:   { label: '부분 처리',   cls: 'bg-amber-100 text-amber-700'       },
  COMPLETED: { label: '최종 승인',   cls: 'bg-emerald-100 text-emerald-700'   },
  REJECTED:  { label: '반려됨',     cls: 'bg-rose-100 text-rose-700'          },
  CANCELLED: { label: '취소됨',     cls: 'bg-slate-100 text-slate-500'        },
};

function OrderStatusBadge({ status }) {
  const cfg = ORDER_STATUS_MAP[status] || { label: status || '-', cls: 'bg-slate-100 text-slate-600' };
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold ${cfg.cls}`}>
      {cfg.label}
    </span>
  );
}

function BulkResultPanel({ result, onClose }) {
  if (!result) return null;
  const { successCount, autoRejectCount, failureCount, failures } = result;
  const total      = (successCount ?? 0) + (autoRejectCount ?? 0) + (failureCount ?? 0);
  const allSuccess = autoRejectCount === 0 && failureCount === 0;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-4"
      onClick={(e) => e.target === e.currentTarget && onClose()}>
      <div className="absolute inset-0 bg-slate-900/40 backdrop-blur-[2px]" onClick={onClose} />
      <div className="relative bg-white rounded-2xl shadow-2xl w-full max-w-md overflow-hidden">
        <div className={`px-6 py-5 ${allSuccess ? 'bg-emerald-500' : 'bg-amber-500'}`}>
          <div className="flex items-center gap-3">
            <svg className="w-8 h-8 text-white shrink-0" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor">
              {allSuccess
                ? <path strokeLinecap="round" strokeLinejoin="round" d="M9 12.75L11.25 15 15 9.75M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
                : <path strokeLinecap="round" strokeLinejoin="round" d="M12 9v3.75m-9.303 3.376c-.866 1.5.217 3.374 1.948 3.374L13.949 3.378c-.866-1.5-3.032-1.5-3.898 0L2.697 16.126zM12 15.75h.007v.008H12v-.008z" />
              }
            </svg>
            <div>
              <h3 className="text-lg font-bold text-white">일괄 승인 처리 완료</h3>
              <p className="text-sm text-white/80">총 {total}건 처리됨</p>
            </div>
          </div>
        </div>
        <div className="px-6 py-5 space-y-4">
          <div className="grid grid-cols-3 gap-3">
            <div className="bg-emerald-50 border border-emerald-100 rounded-xl p-3 text-center">
              <p className="text-2xl font-bold text-emerald-600">{successCount}</p>
              <p className="text-xs text-emerald-600 font-medium mt-0.5">승인 완료</p>
            </div>
            <div className="bg-amber-50 border border-amber-100 rounded-xl p-3 text-center">
              <p className="text-2xl font-bold text-amber-600">{autoRejectCount}</p>
              <p className="text-xs text-amber-600 font-medium mt-0.5">재고부족 반려</p>
            </div>
            <div className="bg-rose-50 border border-rose-100 rounded-xl p-3 text-center">
              <p className="text-2xl font-bold text-rose-600">{failureCount}</p>
              <p className="text-xs text-rose-600 font-medium mt-0.5">처리 실패</p>
            </div>
          </div>
          {autoRejectCount > 0 && (
            <div className="flex items-start gap-2.5 bg-amber-50 border border-amber-200 rounded-xl px-4 py-3">
              <svg className="w-4 h-4 text-amber-500 mt-0.5 shrink-0" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor">
                <path strokeLinecap="round" strokeLinejoin="round" d="M11.25 11.25l.041-.02a.75.75 0 011.063.852l-.708 2.836a.75.75 0 001.063.853l.041-.021M21 12a9 9 0 11-18 0 9 9 0 0118 0zm-9-3.75h.008v.008H12V8.25z" />
              </svg>
              <div>
                <p className="text-xs font-semibold text-amber-800">재고 부족 자동 반려 안내</p>
                <p className="text-xs text-amber-700 mt-0.5">
                  재고가 부족한 {autoRejectCount}건은 자동으로 반려 처리되었습니다.
                  각 발주의 <strong>예치금은 전액 자동 환불</strong>되었습니다.
                </p>
              </div>
            </div>
          )}
          {failures?.length > 0 && (
            <div className="border border-rose-100 rounded-xl overflow-hidden">
              <div className="bg-rose-50 px-4 py-2 text-xs font-semibold text-rose-700">처리 실패 내역</div>
              <ul className="divide-y divide-rose-50">
                {failures.map((f) => (
                  <li key={f.orderId} className="px-4 py-2.5 flex items-start gap-3">
                    <span className="shrink-0 text-xs font-medium text-slate-700">주문 #{f.orderId}</span>
                    <span className="text-xs text-rose-600">{f.reason}</span>
                  </li>
                ))}
              </ul>
            </div>
          )}
          <button onClick={onClose}
            className="w-full py-2.5 text-sm font-semibold rounded-xl bg-slate-800 text-white hover:bg-slate-700 active:scale-[0.98] transition-all">
            확인
          </button>
        </div>
      </div>
    </div>
  );
}

/** 목록에서는 승인·반려하지 않는다. 행 어디를 눌러도 상세로 가고, 승인·반려는 상세에서 최종 확인 뒤에 한다 (돈이 걸린 처리) */
function OrderTable({ orders, checkedIds, onCheckAll, onCheck }) {
  const navigate = useNavigate();
  const allChecked  = orders.length > 0 && checkedIds.size === orders.length;
  const someChecked = checkedIds.size > 0 && !allChecked;

  const formatDate = (val) => {
    if (!val) return '-';
    const d = new Date(val);
    return isNaN(d) ? val : d.toLocaleString('ko-KR');
  };
  const formatCurrency = (val) =>
    val != null ? `${Number(val).toLocaleString('ko-KR')}원` : '-';

  const openDetail = (id) => navigate(`/admin/orders/${id}`);

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
      <div className="overflow-x-auto">
        <table className="min-w-full divide-y divide-slate-200">
          <thead className="bg-slate-50">
            <tr>
              <th className="px-5 py-3 w-10">
                <input type="checkbox" checked={allChecked}
                  ref={(el) => { if (el) el.indeterminate = someChecked; }}
                  onChange={(e) => onCheckAll(e.target.checked)}
                  className="w-4 h-4 rounded text-indigo-600 border-slate-300 focus:ring-indigo-500 cursor-pointer" />
              </th>
              {['주문번호', '요청자', '대표 품목', '총 금액', '주문일시', '상태'].map((h) => (
                <th key={h} className="px-4 py-3 text-left text-[11px] font-semibold text-slate-500 uppercase tracking-wider whitespace-nowrap">{h}</th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100 bg-white">
            {orders.map((order) => {
              const checked = checkedIds.has(order.orderRequestId);
              return (
                <tr key={order.orderRequestId}
                  tabIndex={0}
                  aria-label={`발주 #${order.orderRequestId} 상세 보기`}
                  onClick={() => openDetail(order.orderRequestId)}
                  onKeyDown={(e) => { if (e.key === 'Enter') openDetail(order.orderRequestId); }}
                  className={`cursor-pointer hover:bg-indigo-50/40 focus:outline-none focus-visible:bg-indigo-50/60 transition-colors ${checked ? 'bg-indigo-50/30' : ''}`}>
                  {/* 체크 칸을 눌러도 상세로 넘어가지 않게 막는다 */}
                  <td className="px-5 py-3.5" onClick={(e) => e.stopPropagation()}>
                    <input type="checkbox" checked={checked}
                      onChange={(e) => onCheck(order.orderRequestId, e.target.checked)}
                      className="w-4 h-4 rounded text-indigo-600 border-slate-300 focus:ring-indigo-500 cursor-pointer" />
                  </td>
                  <td className="px-4 py-3.5 text-sm font-semibold text-slate-700">#{order.orderRequestId}</td>
                  <td className="px-4 py-3.5">
                    <p className="text-sm font-medium text-slate-800"><PersonName name={order.employeeName || '-'} /></p>
                    <p className="text-xs text-slate-400 mt-0.5 whitespace-nowrap">{order.storeName || '소속 없음'}</p>
                  </td>
                  <td className="px-4 py-3.5">
                    <p className="text-sm text-slate-700">{order.representativeItemName || '-'}</p>
                    {order.itemCount > 1 && (
                      <p className="text-xs text-slate-400 mt-0.5">외 {order.itemCount - 1}건</p>
                    )}
                  </td>
                  <td className="px-4 py-3.5 text-sm font-semibold text-slate-800 text-right whitespace-nowrap">
                    {formatCurrency(order.totalPrice)}
                  </td>
                  <td className="px-4 py-3.5 text-xs text-slate-500 whitespace-nowrap">{formatDate(order.requestDate)}</td>
                  <td className="px-4 py-3.5"><OrderStatusBadge status={order.status} />
                    <DueDateText date={order.deliveryDueDate} open={isOrderOpen(order.status)} inList />
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </div>
  );
}

export default function OrderAdmPage() {
  const [orders, setOrders]           = useState([]);
  const [loading, setLoading]         = useState(true);
  const [totalPages, setTotalPages]   = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  // 탭·검색어·쪽은 주소에 둔다: 상세를 보고 뒤로 와도 보던 쪽 그대로다
  const [params, setParams] = useSearchParams();
  const activeTab = TABS.some((t) => t.key === params.get('tab')) ? params.get('tab') : 'ALL';
  const keyword = params.get('q') || '';
  const page = Math.max(0, Math.floor(Number(params.get('page'))) || 0);
  const latest = useRef(0);   // 쪽을 빠르게 넘길 때 늦게 온 앞 쪽의 응답이 덮지 않게 한다
  const [checkedIds, setCheckedIds]   = useState(new Set());
  const [bulkProcessing, setBulkProc] = useState(false);
  const [bulkResult, setBulkResult]   = useState(null);
  const [summaryData, setSummaryData] = useState(null);
  const [isDownloading, setIsDownloading] = useState(false);

  const go = useCallback((tab, q, pg, options) => {
    setParams({ ...(tab !== 'ALL' && { tab }), ...(q && { q }), ...(pg > 0 && { page: String(pg) }) }, options);
  }, [setParams]);

  const loadOrders = useCallback((tab, q, pg) => {
    const seq = ++latest.current;
    setLoading(true);
    setCheckedIds(new Set());   // 보이지 않는 쪽의 발주가 함께 승인되지 않게 선택은 쪽마다 새로 한다
    getStoreOrderPage({ statuses: TABS.find((t) => t.key === tab).statuses, keyword: q, page: pg, size: PAGE_SIZE })
      .then((data) => {
        if (seq !== latest.current) return;
        // 승인으로 목록이 줄어 이 쪽이 없어졌으면 마지막 쪽으로 간다
        if (pg > 0 && pg >= data.totalPages) { go(tab, q, Math.max(0, data.totalPages - 1), { replace: true }); return; }
        setOrders(data.content || []);
        setTotalPages(data.totalPages || 0);
        setTotalElements(data.totalElements || 0);
      })
      .catch(() => { if (seq === latest.current) { setOrders([]); setTotalPages(0); setTotalElements(0); } })
      .finally(() => { if (seq === latest.current) setLoading(false); });
  }, [go]);

  const loadSummary = useCallback(() => {
    getDashboardSummary()
      .then((data) => setSummaryData(data))
      .catch(() => {});
  }, []);

  useEffect(() => { loadOrders(activeTab, keyword, page); }, [activeTab, keyword, page, loadOrders]);
  useEffect(() => { loadSummary(); }, [loadSummary]);

  const handleTabChange = (tab) => go(tab, keyword, 0);
  const handlePageChange = (pg) => { go(activeTab, keyword, pg); window.scrollTo({ top: 0, behavior: 'smooth' }); };
  const handleCheckAll  = (checked) => setCheckedIds(checked ? new Set(orders.map((o) => o.orderRequestId)) : new Set());
  const handleCheck = (id, checked) => setCheckedIds((prev) => {
    const next = new Set(prev);
    checked ? next.add(id) : next.delete(id);
    return next;
  });

  const handleBulkApprove = async () => {
    if (checkedIds.size === 0) return;
    const paidOrders = orders.filter((o) => checkedIds.has(o.orderRequestId) && (o.status === 'ORDERED' || o.status === 'PAID'));
    if (paidOrders.length === 0) {
      Toast.warning('본사 승인 대기(ORDERED) 상태의 발주만 일괄 승인할 수 있습니다.');
      return;
    }
    const nonPaid = checkedIds.size - paidOrders.length;
    const total = paidOrders.reduce((sum, o) => sum + (Number(o.totalPrice) || 0), 0);
    // 돈이 걸린 처리라 한 번 더 묻는다 — 몇 건·얼마인지, 재고가 모자라면 그 발주는 자동 반려·환불된다는 것까지
    const ok = await confirmDialog(
      `본사 승인 대기 발주 ${paidOrders.length}건(합계 ${total.toLocaleString('ko-KR')}원)을 한꺼번에 최종 승인할까요?
`
        + (nonPaid > 0 ? `승인할 수 없는 상태의 ${nonPaid}건은 빼고 처리합니다.
` : '')
        + '본사 재고가 모자란 발주는 자동으로 반려되고 예치금이 환불됩니다.',
      { title: '일괄 최종 승인', confirmLabel: `${paidOrders.length}건 최종 승인`, danger: false },
    );
    if (!ok) return;
    setBulkProc(true);
    try {
      const result = await bulkApprove(paidOrders.map((o) => ({ orderId: o.orderRequestId, quantityKey: o.quantityKey })));
      setBulkResult(result);
      loadOrders(activeTab, keyword, page);
      loadSummary();
    } catch (err) {
      if (isStaleDataError(err)) { loadOrders(activeTab, keyword, page); loadSummary(); }
    }
    finally { setBulkProc(false); }
  };

  const handleRefresh = () => {
    loadOrders(activeTab, keyword, page);
    loadSummary();
    Toast.info('발주 현황을 새로고침했습니다.');
  };

  const handleExcelDownload = async () => {
    setIsDownloading(true);
    try {   
      const response = await client.get('/admin/orders/excel', {
        errorContext: '엑셀 파일을 내려받지 못했습니다.',
        responseType: 'blob',
      });

      const blob = new Blob([response.data], {
        type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      });
      const url = window.URL.createObjectURL(blob);

      const link = document.createElement('a');
      link.href = url;
      const date = new Date();
      const dateString = date.getFullYear() +
        String(date.getMonth() + 1).padStart(2, '0') +
        String(date.getDate()).padStart(2, '0');

      link.download = `발주내역리스트_${dateString}.xlsx`;
      document.body.appendChild(link);
      link.click();
      
      document.body.removeChild(link);
      window.URL.revokeObjectURL(url);
      
      Toast.success('엑셀 파일이 성공적으로 다운로드되었습니다.');

    } catch (error) {
      console.error('Excel download error:', error);
      /* interceptor */
    } finally {
      setIsDownloading(false);
    }
  };

  const checkedPaidCount = orders.filter((o) => checkedIds.has(o.orderRequestId) && (o.status === 'ORDERED' || o.status === 'PAID')).length;

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      {/* 헤더 */}
      <div className="flex items-start justify-between flex-wrap gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">발주 관리</h2>
          <p className="text-sm text-slate-500 mt-0.5">매장 발주(점주 결제 완료) 최종 승인·반려 — 행을 눌러 상세에서 처리합니다</p>
        </div>
        <div className="flex items-center gap-2 flex-wrap">
          <button
            onClick={handleExcelDownload}
            disabled={isDownloading}
            className="flex items-center gap-1.5 px-4 py-2 text-sm font-medium rounded-xl bg-white border border-slate-200 text-slate-600 hover:bg-slate-50 transition-all shadow-sm disabled:opacity-60 disabled:cursor-not-allowed">
            {isDownloading ? (
              <Spinner size="sm" className="text-emerald-600" />
            ) : (
              <svg className="w-4 h-4 text-emerald-600" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor">
                <path strokeLinecap="round" strokeLinejoin="round" d="M3 16.5v2.25A2.25 2.25 0 005.25 21h13.5A2.25 2.25 0 0021 18.75V16.5M16.5 12L12 16.5m0 0L7.5 12m4.5 4.5V3" />
              </svg>
            )}
            {isDownloading ? '다운로드 중...' : '엑셀 다운로드'}
          </button>
          <button onClick={handleRefresh}
            className="flex items-center gap-1.5 px-4 py-2 text-sm font-medium rounded-xl bg-white border border-slate-200 text-slate-600 hover:bg-slate-50 transition-all shadow-sm">
            <svg className="w-4 h-4" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor">
              <path strokeLinecap="round" strokeLinejoin="round" d="M16.023 9.348h4.992v-.001M2.985 19.644v-4.992m0 0h4.992m-4.993 0l3.181 3.183a8.25 8.25 0 0013.803-3.7M4.031 9.865a8.25 8.25 0 0113.803-3.7l3.181 3.182m0-4.991v4.99" />
            </svg>
            새로고침
          </button>
        </div>
      </div>

      {/* ── 상단 발주 요약 패널 (매장 발주만 센 숫자) ── */}
      {summaryData && (
        <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
          <div className="bg-white p-5 rounded-2xl border border-slate-200 shadow-sm flex flex-col justify-center">
            <p className="text-xs font-semibold text-slate-500 mb-1">총 누적 발주</p>
            <p className="text-2xl font-bold text-slate-800">{summaryData.totalOrderCount?.toLocaleString() || 0}건</p>
          </div>
          <div className="bg-indigo-50 p-5 rounded-2xl border border-indigo-100 shadow-sm flex flex-col justify-center">
            <p className="text-xs font-semibold text-indigo-600 mb-1">금일 신규 발주</p>
            <p className="text-2xl font-bold text-indigo-700">{summaryData.todayNewOrderCount?.toLocaleString() || 0}건</p>
          </div>
          <div className="bg-emerald-50 p-5 rounded-2xl border border-emerald-100 shadow-sm flex flex-col justify-center">
            <p className="text-xs font-semibold text-emerald-600 mb-1">승인 완료</p>
            <p className="text-2xl font-bold text-emerald-700">{summaryData.completedOrderCount?.toLocaleString() || 0}건</p>
          </div>
          <div className="bg-rose-50 p-5 rounded-2xl border border-rose-100 shadow-sm flex flex-col justify-center">
            <p className="text-xs font-semibold text-rose-600 mb-1">반려 처리</p>
            <p className="text-2xl font-bold text-rose-700">{summaryData.rejectedOrderCount?.toLocaleString() || 0}건</p>
          </div>
        </div>
      )}

      {/* 일괄 승인 액션 바 */}
      {checkedIds.size > 0 && (
        <div className="flex items-center justify-between bg-indigo-50 border border-indigo-200 rounded-2xl px-5 py-3.5">
          <div className="flex items-center gap-2 text-sm text-indigo-700">
            <svg className="w-4 h-4 text-indigo-500" fill="none" viewBox="0 0 24 24" strokeWidth="2.5" stroke="currentColor">
              <path strokeLinecap="round" strokeLinejoin="round" d="M9 12.75L11.25 15 15 9.75M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
            </svg>
            <span>
              <strong>{checkedIds.size}건</strong> 선택됨
              {checkedPaidCount < checkedIds.size && (
                <span className="ml-1 text-xs text-indigo-500">(승인 가능: {checkedPaidCount}건)</span>
              )}
            </span>
          </div>
          <div className="flex gap-2">
            <button onClick={() => setCheckedIds(new Set())}
              className="px-3 py-1.5 text-xs font-medium rounded-lg text-slate-600 hover:bg-slate-100 transition-colors">
              선택 해제
            </button>
            <button onClick={handleBulkApprove} disabled={bulkProcessing || checkedPaidCount === 0}
              className="flex items-center gap-2 px-5 py-2 text-sm font-semibold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-60 disabled:cursor-not-allowed active:scale-[0.98] transition-all shadow-sm">
              {bulkProcessing
                ? <><Spinner size="sm" className="text-white" /> 처리 중...</>
                : <>
                    <svg className="w-4 h-4" fill="none" viewBox="0 0 24 24" strokeWidth="2.5" stroke="currentColor">
                      <path strokeLinecap="round" strokeLinejoin="round" d="M9 12.75L11.25 15 15 9.75M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
                    </svg>
                    선택 발주 일괄 승인 ({checkedPaidCount}건)
                  </>
              }
            </button>
          </div>
        </div>
      )}

      {/* 탭 필터 — [매장 수정 요청]·[배송 관리]와 같은 모양 (글자 + 아래 남색 줄) */}
      <div role="tablist" aria-label="발주 상태" className="flex flex-wrap border-b border-slate-200">
        {TABS.map((tab) => {
          const isActive = tab.key === activeTab;
          const textCls = isActive ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900';
          return (
            <button key={tab.key} type="button" role="tab" aria-selected={isActive}
              onClick={() => handleTabChange(tab.key)}
              className={`relative px-4 py-3 text-[15px] transition-colors ${textCls}`}>
              {tab.label}
              <span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${isActive ? 'opacity-100' : 'opacity-0'}`} />
            </button>
          );
        })}
      </div>

      <ListSearch value={{ q: keyword }} onChange={({ q }) => go(activeTab, q, 0)} placeholder="주문번호, 요청자, 매장, 품목"
        total={loading && orders.length === 0 ? null : totalElements} note={totalPages > 1 && ` · ${page + 1} / ${totalPages}쪽`} />

      {loading && orders.length === 0 && (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm flex items-center justify-center py-20 gap-3 text-slate-400">
          <Spinner size="lg" /><span className="text-sm">발주 목록을 불러오는 중...</span>
        </div>
      )}
      {!loading && orders.length === 0 && (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm">
          <EmptyState message={keyword ? `'${keyword}'(으)로 찾은 발주가 없습니다.` : '해당 조건의 발주 내역이 없습니다.'} />
        </div>
      )}
      {/* 쪽을 넘기는 동안에는 보던 목록을 흐리게 두어 화면이 출렁이지 않게 한다 */}
      {orders.length > 0 && (
        <div aria-busy={loading} className={`space-y-4 transition-opacity ${loading ? 'opacity-50 pointer-events-none' : ''}`}>
          <OrderTable orders={orders} checkedIds={checkedIds}
            onCheckAll={handleCheckAll} onCheck={handleCheck} />
          <Pagination page={page} totalPages={totalPages} onPageChange={handlePageChange} />
        </div>
      )}

      {bulkResult && (
        <BulkResultPanel result={bulkResult} onClose={() => setBulkResult(null)} />
      )}
    </div>
  );
}
