import { useState, useEffect, useCallback } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { getAdminDepositList } from '../../../api/adminDepositApi';
import Spinner from '../../../components/common/Spinner';
import EmptyState from '../../../components/common/EmptyState';
import { DepositPageHeader, Pagination, SignedAmount, TransactionTypeBadge } from '../../../components/deposit/DepositShared';

const PAGE_SIZE = 10;

/** 본사 — 거래 이력. 전 가맹점의 예치금 충전·결제·환불 흐름과 이번 달 합계를 본다. */
export default function DepositHistoryAdmPage() {
  const navigate = useNavigate();
  const [histories, setHistories] = useState([]);
  const [summary, setSummary] = useState({ totalBalance: 0, monthlyCharge: 0, monthlyUsage: 0 });
  const [loading, setLoading] = useState(true);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(1);
  const [filters, setFilters] = useState({ type: '', keyword: '' });

  const load = useCallback((pg) => {
    setLoading(true);
    getAdminDepositList({ page: pg, size: PAGE_SIZE, ...filters })
      .then((data) => {
        setHistories(data.histories?.content || []);
        setTotalPages(data.histories?.totalPages || 0);
        if (data.summary) setSummary(data.summary);
      })
      .catch(() => { /* interceptor */ })
      .finally(() => setLoading(false));
  }, [filters]);

  useEffect(() => { load(page); }, [page, load]);

  const search = (e) => {
    e.preventDefault();
    setPage(0);
    load(0);
  };

  const cards = [
    { label: '전체 가맹점 예치금 잔액', value: `${summary.totalBalance.toLocaleString('ko-KR')}원`, cls: 'bg-indigo-600 text-white', sub: 'text-indigo-100' },
    // 충전에서 카드로 돌려준 금액을 뺀 값이라 음수일 수 있다
    { label: '이번 달 충전 (카드 취소 뺌)', value: `${summary.monthlyCharge < 0 ? '−' : '+'}${Math.abs(summary.monthlyCharge).toLocaleString('ko-KR')}원`, cls: 'bg-indigo-50 text-indigo-700', sub: 'text-slate-600' },
    { label: '이번 달 발주 결제', value: `−${summary.monthlyUsage.toLocaleString('ko-KR')}원`, cls: 'bg-slate-50 text-slate-800', sub: 'text-slate-600' },
  ];

  return (
    <div className="space-y-6">
      <DepositPageHeader title="거래 이력" description="전 가맹점의 예치금 충전·발주 결제·환불 내역입니다. 한 줄을 누르면 그 거래가 어떻게 이루어졌는지 자세히 볼 수 있습니다." />

      <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
        {cards.map((c) => (
          <div key={c.label} className={`rounded-[10px] px-5 py-4 ${c.cls}`}>
            <p className={`text-sm ${c.sub}`}>{c.label}</p>
            <p className="mt-1 text-2xl font-semibold tabular-nums">{c.value}</p>
          </div>
        ))}
      </div>

      <form onSubmit={search} className="flex flex-wrap gap-2">
        <select value={filters.type} onChange={(e) => setFilters({ ...filters, type: e.target.value })}
          className="px-3 py-2.5 text-sm border border-slate-300 rounded-[10px] bg-white min-w-[140px]">
          <option value="">모든 거래</option>
          <option value="CHARGE">충전만</option>
          <option value="PAYMENT">결제만</option>
          <option value="REFUND">환불만</option>
          <option value="CARD_CANCEL">카드 취소만</option>
          <option value="CARD_CANCEL_REVERT">취소 되돌림만</option>
        </select>
        <input type="text" placeholder="가맹점 이름으로 검색" value={filters.keyword}
          onChange={(e) => setFilters({ ...filters, keyword: e.target.value })}
          className="flex-1 min-w-[200px] px-3 py-2.5 text-sm border border-slate-300 rounded-[10px] focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
        <button type="submit" className="px-6 py-2.5 text-sm rounded-full bg-indigo-600 text-white hover:bg-indigo-700">조회</button>
      </form>

      {loading ? (
        <div className="flex justify-center py-20"><Spinner size="lg" /></div>
      ) : histories.length === 0 ? (
        <EmptyState message="조건에 맞는 예치금 내역이 없습니다." />
      ) : (
        <>
          <div className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
            <div className="overflow-x-auto">
              <table className="min-w-full text-sm">
                <thead className="bg-indigo-50/60 text-xs text-slate-600">
                  <tr>
                    {['발생 일시', '가맹점', '구분', '상세 내용', '금액', '거래 후 잔액'].map((h) => (
                      <th key={h} className={`px-5 py-3 font-semibold ${h === '금액' || h === '거래 후 잔액' ? 'text-right' : 'text-left'}`}>{h}</th>
                    ))}
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100">
                  {histories.map((h) => (
                    <tr key={h.id} onClick={() => navigate(`/admin/deposit/history/${h.id}`)} className="cursor-pointer hover:bg-indigo-50/30">
                      <td className="px-5 py-3.5 text-xs text-slate-500 whitespace-nowrap">{new Date(h.createdAt).toLocaleString('ko-KR')}</td>
                      <td className="px-5 py-3.5 text-slate-800 whitespace-nowrap">{h.storeName}</td>
                      <td className="px-5 py-3.5"><TransactionTypeBadge type={h.type} /></td>
                      <td className="px-5 py-3.5 text-slate-600">
                        <Link to={`/admin/deposit/history/${h.id}`} onClick={(e) => e.stopPropagation()} className="hover:text-indigo-700 hover:underline">{h.description || '상세 보기'}</Link>
                      </td>
                      <td className="px-5 py-3.5 text-right whitespace-nowrap"><SignedAmount type={h.type} amount={h.amount} /></td>
                      <td className="px-5 py-3.5 text-right text-slate-700 tabular-nums whitespace-nowrap">{Number(h.balanceAfter || 0).toLocaleString('ko-KR')}원</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
          <Pagination page={page} totalPages={totalPages} onPageChange={setPage} />
        </>
      )}
    </div>
  );
}
