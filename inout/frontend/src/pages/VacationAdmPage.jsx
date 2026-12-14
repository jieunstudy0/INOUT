import { useState, useEffect, useCallback, useRef } from 'react';
import { getVacationList } from '../api/vacationAdmApi.js';
import { getStores } from '../api/adminUserApi';
import ListSearch from '../components/common/ListSearch';
import { LEAVE_TYPE_LABEL, LEAVE_TYPE_SELECT } from '../utils/leave';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';

const PAGE_SIZE = 10;

const TABS = [
  { key: null, label: '전체' },
  { key: 'PENDING', label: '대기' },
  { key: 'APPROVED', label: '승인' },
  { key: 'REJECTED', label: '반려' },
  { key: 'HOLD', label: '보류' },
  { key: 'CANCELLED', label: '취소' },
];

const STATUS_META = {
  PENDING: { label: '대기', dot: 'bg-amber-400', cls: 'bg-amber-50 text-amber-700 border border-amber-200' },
  APPROVED: { label: '승인', dot: 'bg-emerald-500', cls: 'bg-emerald-50 text-emerald-700 border border-emerald-200' },
  REJECTED: { label: '반려', dot: 'bg-rose-500', cls: 'bg-rose-50 text-rose-700 border border-rose-200' },
  HOLD: { label: '보류', dot: 'bg-slate-400', cls: 'bg-slate-100 text-slate-600 border border-slate-200' },
  CANCELLED: { label: '취소', dot: 'bg-slate-300', cls: 'bg-white text-slate-500 border border-slate-200' },
};

function LeaveStatusBadge({ status }) {
  const meta = STATUS_META[status] || { label: status, dot: 'bg-slate-400', cls: 'bg-slate-100 text-slate-600' };
  return (
    <span className={`inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-semibold ${meta.cls}`}>
      <span className={`w-1.5 h-1.5 rounded-full ${meta.dot} inline-block`} />
      {meta.label}
    </span>
  );
}

function Pagination({ page, totalPages, onPageChange }) {
  if (totalPages <= 1) return null;
  const start = Math.max(0, page - 2);
  const end = Math.min(totalPages, start + 5);
  const pages = Array.from({ length: end - start }, (_, i) => start + i);
  const base = 'w-8 h-8 flex items-center justify-center rounded-lg text-sm font-medium transition-colors';

  return (
    <div className="flex items-center gap-1">
      <button disabled={page === 0} onClick={() => onPageChange(page - 1)} className={`${base} ${page === 0 ? 'text-slate-300' : 'text-slate-500 hover:bg-slate-100'}`}>&lt;</button>
      {pages.map((p) => (
        <button key={p} onClick={() => onPageChange(p)} className={`${base} ${p === page ? 'bg-indigo-600 text-white' : 'text-slate-600 hover:bg-slate-100'}`}>{p + 1}</button>
      ))}
      <button disabled={page >= totalPages - 1} onClick={() => onPageChange(page + 1)} className={`${base} ${page >= totalPages - 1 ? 'text-slate-300' : 'text-slate-500 hover:bg-slate-100'}`}>&gt;</button>
    </div>
  );
}

function VacationTable({ leaves }) {
  const formatDate = (val) => {
    if (!val) return '-';
    const d = new Date(val);
    return isNaN(d) ? val : d.toLocaleDateString('ko-KR');
  };
  const formatDateTime = (val) => {
    if (!val) return '-';
    const d = new Date(val);
    return isNaN(d) ? val : d.toLocaleString('ko-KR', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' });
  };

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
      <div className="overflow-x-auto">
        <table className="min-w-full divide-y divide-slate-200">
          <thead className="bg-slate-50">
            <tr>
              {['매장', '신청자', '연차기간', '종류', '신청일자', '상태'].map((label) => (
                <th key={label} className="px-5 py-3 text-left text-[11px] font-semibold text-slate-500 uppercase tracking-wider whitespace-nowrap">
                  {label}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100 bg-white">
            {leaves.map((leave) => (
              <tr key={leave.leaveId} className="hover:bg-slate-50 transition-colors">
                <td className="px-5 py-3.5">
                  {/* 연차를 쓴 매장: 신청할 때의 소속 매장 (직원이 나중에 옮겨도 바뀌지 않는다) */}
                  <span className="text-sm font-medium text-slate-700 whitespace-nowrap">{leave.storeName || '-'}</span>
                </td>
                <td className="px-5 py-3.5"><span className="text-sm font-semibold text-slate-800 whitespace-nowrap">{leave.employeeName}</span></td>
                <td className="px-5 py-3.5"><span className="text-sm text-slate-700 whitespace-nowrap">{formatDate(leave.startDate)} ~ {formatDate(leave.endDate)}</span></td>
                <td className="px-5 py-3.5"><span className="text-sm text-slate-600 whitespace-nowrap">{LEAVE_TYPE_LABEL[leave.type] || leave.type}</span></td>
                <td className="px-5 py-3.5 text-xs text-slate-500 whitespace-nowrap">{formatDateTime(leave.createdAt)}</td>
                <td className="px-5 py-3.5">
                  <LeaveStatusBadge status={leave.status} />
                  {leave.status === 'REJECTED' && leave.rejectReason && (
                    <p className="mt-1 text-xs text-rose-600 max-w-[200px] truncate" title={leave.rejectReason}>반려: {leave.rejectReason}</p>
                  )}
                  {leave.status === 'HOLD' && leave.holdReason && (
                    <p className="mt-1 text-xs text-slate-500 max-w-[200px] truncate" title={leave.holdReason}>보류: {leave.holdReason}</p>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

/** 본사 연차 모니터링 — 조회 전용 (승인/반려는 OWNER) */
export default function VacationAdmPage() {
  const [leaves, setLeaves] = useState([]);
  const [loading, setLoading] = useState(true);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [activeTab, setActiveTab] = useState(null);
  const [stores, setStores] = useState([]);
  const [filter, setFilter] = useState({ storeId: '', type: '', q: '' });
  const [total, setTotal] = useState(0);

  useEffect(() => { getStores().then((s) => setStores(s || [])).catch(() => {}); }, []);

  // 늦게 온 예전 응답이 지금 조건의 목록을 덮지 않게 한다
  const latest = useRef(0);
  const load = useCallback(() => {
    const seq = ++latest.current;
    setLoading(true);
    getVacationList({
      status: activeTab || undefined,
      storeId: filter.storeId || undefined,
      type: filter.type || undefined,
      keyword: filter.q || undefined,
      page,
      size: PAGE_SIZE,
    })
      .then((data) => {
        if (seq !== latest.current) return;
        setLeaves(data.content || []);
        setTotalPages(data.totalPages || 0);
        setTotal(data.totalElements || 0);
      })
      .catch(() => {
        if (seq !== latest.current) return;
        setLeaves([]);
        setTotalPages(0);
        setTotal(0);
      })
      .finally(() => { if (seq === latest.current) setLoading(false); });
  }, [activeTab, filter, page]);

  useEffect(() => { load(); }, [load]);

  const handleTabChange = (key) => { setActiveTab(key); setPage(0); };
  const handleFilter = (next) => { setFilter(next); setPage(0); };
  const filtered = Object.values(filter).some(Boolean);

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div className="flex items-start justify-between flex-wrap gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">연차 현황 (모니터링)</h2>
          <p className="text-sm text-slate-500 mt-0.5">
            전사 연차 신청을 조회합니다. 승인·반려·보류는 소속 가맹점주가 처리합니다.
          </p>
        </div>
        <button
          type="button"
          onClick={load}
          className="flex items-center gap-1.5 px-4 py-2 text-sm font-medium rounded-xl bg-white border border-slate-200 text-slate-600 hover:bg-slate-50 hover:border-slate-300 transition-all shadow-sm"
        >
          새로고침
        </button>
      </div>

      <div className="rounded-xl border border-slate-200 bg-slate-50 px-4 py-3 text-xs text-slate-600">
        본사 화면은 조회 전용입니다. 연차 심사가 필요하면 해당 매장 점주 계정에서 처리하세요.
      </div>

      {/* 상단 대표 메뉴와 같은 모양의 상태 탭 (점주 연차 관리와 같다) */}
      <div role="tablist" aria-label="연차 상태" className="flex flex-wrap border-b border-slate-200">
        {TABS.map((tab) => {
          const isActive = activeTab === tab.key;
          const meta = tab.key ? STATUS_META[tab.key] : null;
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
              {meta && <span className={`w-2 h-2 rounded-full ${meta.dot}`} aria-hidden="true" />}
              {tab.label}
              <span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${isActive ? 'opacity-100' : 'opacity-0'}`} />
            </button>
          );
        })}
      </div>

      <ListSearch value={filter} onChange={handleFilter} placeholder="직원 이름" total={loading ? null : total}
        selects={[{ key: 'storeId', label: '연차를 쓴 매장', all: '모든 매장', options: stores.map((s) => [s.id, s.name]) }, LEAVE_TYPE_SELECT]} />

      {loading && (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm flex items-center justify-center py-20 gap-3 text-slate-400">
          <Spinner size="lg" /><span className="text-sm">연차 신청 목록을 불러오는 중...</span>
        </div>
      )}

      {!loading && leaves.length === 0 && (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm">
          <EmptyState message={filtered ? '조건에 맞는 연차 신청이 없습니다.' : activeTab ? `'${STATUS_META[activeTab]?.label}' 상태의 연차 신청이 없습니다.` : '연차 신청 내역이 없습니다.'} />
        </div>
      )}

      {!loading && leaves.length > 0 && <VacationTable leaves={leaves} />}

      {!loading && totalPages > 1 && (
        <div className="flex justify-center">
          <Pagination page={page} totalPages={totalPages} onPageChange={setPage} />
        </div>
      )}
    </div>
  );
}
