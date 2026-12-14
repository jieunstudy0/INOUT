import { useState, useEffect, useCallback, useRef } from 'react';
import { getVacationList, processVacation } from '../api/vacationOwnerApi.js';
import { Toast } from '../utils/toast';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../components/common/ModalFrame';
import { isStaleDataError } from '../utils/resultCodes';
import ListSearch from '../components/common/ListSearch';
import { LEAVE_TYPE_LABEL, LEAVE_TYPE_SELECT } from '../utils/leave';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';

const PAGE_SIZE = 10;

const TABS = [
  { key: null,        label: '전체'   },
  { key: 'PENDING',   label: '대기'   },
  { key: 'APPROVED',  label: '승인'   },
  { key: 'REJECTED',  label: '반려'   },
  { key: 'HOLD',      label: '보류'   },
  { key: 'CANCELLED', label: '취소'   },
];

const STATUS_META = {
  PENDING:  { label: '대기', dot: 'bg-amber-400',   cls: 'bg-amber-50  text-amber-700  border border-amber-200'   },
  APPROVED: { label: '승인', dot: 'bg-emerald-500', cls: 'bg-emerald-50 text-emerald-700 border border-emerald-200' },
  REJECTED: { label: '반려', dot: 'bg-rose-500',    cls: 'bg-rose-50   text-rose-700   border border-rose-200'    },
  HOLD:     { label: '보류', dot: 'bg-slate-400',   cls: 'bg-slate-100 text-slate-600  border border-slate-200'   },
  CANCELLED: { label: '취소', dot: 'bg-slate-300',  cls: 'bg-white text-slate-500 border border-slate-200' },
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
  const end   = Math.min(totalPages, start + 5);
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

/** 처리 종류별 문구·색. 반려·보류는 사유가 꼭 필요하다 (직원이 왜 안 됐는지·왜 기다리는지 알 수 있게). */
const ACTIONS = {
  APPROVED: { title: '연차 승인', button: '승인', btnCls: 'bg-emerald-600 hover:bg-emerald-700', ring: 'focus:ring-emerald-400/40 focus:border-emerald-400', needReason: false },
  REJECTED: { title: '연차 반려', button: '반려', btnCls: 'bg-rose-600 hover:bg-rose-700', ring: 'focus:ring-rose-400/40 focus:border-rose-400', needReason: true,
    placeholder: '예) 같은 날 이미 2명이 연차라 매장 운영이 어렵습니다. 다른 날로 다시 신청해 주세요.' },
  HOLD: { title: '연차 보류', button: '보류', btnCls: 'bg-slate-700 hover:bg-slate-800', ring: 'focus:ring-slate-400/40 focus:border-slate-400', needReason: true,
    placeholder: '예) 그 주 근무표를 확인한 뒤 금요일까지 다시 알려 드리겠습니다.' },
};

/** 일수: 반차는 0.5일, 나머지는 시작~끝 날짜 수 */
function leaveDays(leave) {
  if (leave.type === 'HALF_DAY') return 0.5;
  const s = new Date(leave.startDate);
  const e = new Date(leave.endDate);
  if (Number.isNaN(s.getTime()) || Number.isNaN(e.getTime())) return null;
  return Math.round((e - s) / 86400000) + 1;
}

/**
 * 승인·반려·보류 처리 창. 버튼 한 번으로 바로 처리되지 않게, 신청 내용을 다시 보여 주고 확인을 받는다.
 * 반려·보류는 사유를 적어야 처리 버튼이 눌린다.
 */
function ProcessModal({ leave, action, onClose, onConfirm, submitting }) {
  const meta = ACTIONS[action];
  const [reason, setReason] = useState('');
  const days = leaveDays(leave);
  const reasonOk = !meta.needReason || reason.trim().length >= 2;

  const handleConfirm = () => {
    if (meta.needReason && reason.trim().length < 2) {
      Toast.warning(`${meta.button} 사유를 두 글자 이상 적어 주세요.`);
      return;
    }
    onConfirm(reason.trim());
  };

  return (
    <ModalFrame title={meta.title} subtitle="신청 내용을 확인한 뒤 처리해 주세요." onClose={onClose} busy={submitting}
      footer={(
        <ModalButtons onCancel={onClose} onConfirm={handleConfirm} busy={submitting} disabled={!reasonOk}
          danger={action === 'REJECTED'} confirmLabel={`${meta.button} 처리`} />
      )}>
      <ModalSummary rows={[
        { label: '신청자', value: leave.employeeName },
        { label: '기간', value: `${leave.startDate} ~ ${leave.endDate}${days != null ? ` (${days}일)` : ''}`, strong: true },
        { label: '종류', value: LEAVE_TYPE_LABEL[leave.type] || leave.type },
        { label: '신청 사유', value: leave.reason || '-' },
        leave.status === 'HOLD' && leave.holdReason ? { label: '보류 사유', value: leave.holdReason } : null,
      ]} />
      {meta.needReason && (
        <label className="block">
          <span className="text-sm font-semibold text-slate-800">{meta.button} 사유 <span className="text-rose-600">*</span></span>
          <textarea
            autoFocus
            rows="4"
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            maxLength={500}
            placeholder={meta.placeholder}
            className="mt-1.5 w-full px-4 py-3 text-sm border border-slate-300 rounded-xl focus:outline-none focus:border-indigo-600 resize-none"
          />
          <span className="block text-right text-xs text-slate-400">{reason.length} / 500</span>
        </label>
      )}
      <ModalNotes notes={[
        `처리 결과${meta.needReason ? '와 사유' : ''}는 직원에게 알림으로 갑니다.`,
        action === 'APPROVED' ? '승인하면 직원의 남은 연차에서 빠집니다.' : null,
      ]} />
    </ModalFrame>
  );
}

function VacationTable({ leaves, processingId, onAction }) {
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
              {['신청자', '연차기간', '종류', '신청일자', '상태', '처리'].map((label) => (
                <th key={label} className="px-5 py-3 text-left text-[11px] font-semibold text-slate-500 uppercase tracking-wider whitespace-nowrap">
                  {label}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-slate-100 bg-white">
            {leaves.map((leave) => {
              const isProcessing = processingId === leave.leaveId;
              const isPending = leave.status === 'PENDING' || leave.status === 'HOLD';
              return (
                <tr key={leave.leaveId} className="hover:bg-slate-50 transition-colors">
                  <td className="px-4 py-3.5"><span className="text-sm font-semibold text-slate-800 whitespace-nowrap">{leave.employeeName}</span></td>
                  <td className="px-4 py-3.5">
                    <span className="text-sm text-slate-700 whitespace-nowrap">{formatDate(leave.startDate)} ~ {formatDate(leave.endDate)}</span>
                    {leave.reason && <p className="mt-0.5 text-xs text-slate-400 max-w-[200px] truncate" title={leave.reason}>신청 사유: {leave.reason}</p>}
                  </td>
                  <td className="px-4 py-3.5"><span className="text-sm text-slate-600 whitespace-nowrap">{LEAVE_TYPE_LABEL[leave.type] || leave.type}</span></td>
                  <td className="px-4 py-3.5 text-xs text-slate-500 whitespace-nowrap">{formatDateTime(leave.createdAt)}</td>
                  <td className="px-4 py-3.5">
                    <LeaveStatusBadge status={leave.status} />
                    {leave.status === 'REJECTED' && leave.rejectReason && (
                      <p className="mt-1 text-xs text-rose-600 max-w-[150px] truncate" title={leave.rejectReason}>반려: {leave.rejectReason}</p>
                    )}
                    {leave.status === 'HOLD' && leave.holdReason && (
                      <p className="mt-1 text-xs text-slate-500 max-w-[150px] truncate" title={leave.holdReason}>보류: {leave.holdReason}</p>
                    )}
                  </td>
                  <td className="px-4 py-3.5">
                    {isPending ? (
                      <div className="flex items-center gap-1.5 whitespace-nowrap">
                        <button disabled={!!processingId} onClick={() => onAction(leave, 'APPROVED')}
                          className="px-2.5 py-1 text-[11px] font-semibold rounded-lg bg-emerald-50 text-emerald-700 border border-emerald-200 hover:bg-emerald-100 disabled:opacity-50 transition-colors">
                          {isProcessing ? '...' : '승인'}
                        </button>
                        <button disabled={!!processingId} onClick={() => onAction(leave, 'REJECTED')}
                          className="px-2.5 py-1 text-[11px] font-semibold rounded-lg bg-rose-50 text-rose-700 border border-rose-200 hover:bg-rose-100 disabled:opacity-50 transition-colors">
                          반려
                        </button>
                        {leave.status !== 'HOLD' && (
                          <button disabled={!!processingId} onClick={() => onAction(leave, 'HOLD')}
                            className="px-2.5 py-1 text-[11px] font-semibold rounded-lg bg-slate-100 text-slate-600 border border-slate-200 hover:bg-slate-200 disabled:opacity-50 transition-colors">
                            보류
                          </button>
                        )}
                      </div>
                    ) : (
                      <span className="text-xs text-slate-400">처리 완료</span>
                    )}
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

export default function VacationOwnerPage() {
  const [leaves, setLeaves]         = useState([]);
  const [loading, setLoading]       = useState(true);
  const [page, setPage]             = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [activeTab, setActiveTab]   = useState('PENDING');
  const [filter, setFilter]         = useState({ type: '', q: '' });
  const [total, setTotal]           = useState(0);
  const [processingId, setProcessingId] = useState(null);
  // 처리 창: { leave, action: 'APPROVED' | 'REJECTED' | 'HOLD' }
  const [target, setTarget] = useState(null);

  // 늦게 온 예전 응답이 지금 조건의 목록을 덮지 않게 한다
  const latest = useRef(0);
  const load = useCallback(() => {
    const seq = ++latest.current;
    setLoading(true);
    getVacationList({
      status: activeTab || undefined,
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

  // 승인/반려 처리 후에는 목록을 비동기로 다시 조회해, 새로고침 없이 화면 상태를 즉시 갱신한다.
  const runProcess = async (leaveId, payload, successMessage) => {
    setProcessingId(leaveId);
    try {
      await processVacation(leaveId, payload);
      Toast.success(successMessage);
      load();
      setTarget(null);
    } catch (error) {
      // 토스트는 인터셉터가 표시. 이미 처리된 신청이면 목록을 다시 불러온다
      if (isStaleDataError(error)) {
        load();
        setTarget(null);
      }
    } finally {
      setProcessingId(null);
    }
  };

  const handleConfirm = (reason) => {
    const { leave, action } = target;
    if (action === 'APPROVED') runProcess(leave.leaveId, { status: 'APPROVED' }, '연차 신청을 승인했습니다.');
    if (action === 'REJECTED') runProcess(leave.leaveId, { status: 'REJECTED', rejectReason: reason }, '연차 신청을 반려했습니다. 사유가 직원에게 전달됩니다.');
    if (action === 'HOLD') runProcess(leave.leaveId, { status: 'HOLD', holdReason: reason }, '연차 신청을 보류했습니다. 사유가 직원에게 전달됩니다.');
  };

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div className="flex items-start justify-between flex-wrap gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">연차 관리</h2>
          <p className="text-sm text-slate-500 mt-0.5">직원의 연차(휴가) 신청을 심사하고 승인·반려·보류 처리합니다.</p>
        </div>
        <button type="button" onClick={load} className="flex items-center gap-1.5 px-4 py-2 text-sm font-medium rounded-xl bg-white border border-slate-200 text-slate-600 hover:bg-slate-50 hover:border-slate-300 transition-all shadow-sm">
          새로고침
        </button>
      </div>

      {/* 상단 대표 메뉴와 같은 모양: 글자 탭 + 고른 탭 아래 남색 막대. 상태 색은 점으로 남긴다 */}
      <div role="tablist" aria-label="연차 상태" className="flex flex-wrap border-b border-slate-200">
        {TABS.map((tab) => {
          const isActive = activeTab === tab.key;
          const meta = tab.key ? STATUS_META[tab.key] : null;
          return (
            <button key={String(tab.key)} type="button" role="tab" aria-selected={isActive} onClick={() => handleTabChange(tab.key)}
              className={`relative flex items-center gap-1.5 px-4 py-3 text-[15px] transition-colors ${
                isActive ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900'
              }`}>
              {meta && <span className={`w-2 h-2 rounded-full ${meta.dot}`} aria-hidden="true" />}
              {tab.label}
              <span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${isActive ? 'opacity-100' : 'opacity-0'}`} />
            </button>
          );
        })}
      </div>

      <ListSearch value={filter} onChange={handleFilter} placeholder="직원 이름" total={loading ? null : total}
        selects={[LEAVE_TYPE_SELECT]} />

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

      {!loading && leaves.length > 0 && (
        <VacationTable
          leaves={leaves}
          processingId={processingId}
          onAction={(leave, action) => setTarget({ leave, action })}
        />
      )}

      {!loading && totalPages > 1 && (
        <div className="flex justify-center">
          <Pagination page={page} totalPages={totalPages} onPageChange={setPage} />
        </div>
      )}

      {target && (
        <ProcessModal
          key={`${target.leave.leaveId}-${target.action}`}
          leave={target.leave}
          action={target.action}
          submitting={processingId === target.leave.leaveId}
          onClose={() => setTarget(null)}
          onConfirm={handleConfirm}
        />
      )}
    </div>
  );
}
