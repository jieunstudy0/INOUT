import { useState, useEffect, useCallback } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { getMyDepositHistory } from '../api/depositEmpApi';
import { Toast } from '../utils/toast';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import { Pagination, SignedAmount, TransactionTypeBadge } from '../components/deposit/DepositShared';
import { DepositRequestModal } from '../components/deposit/DepositRequestModals';

const PAGE_SIZE = 10;

const dateTime = (value) => new Date(value).toLocaleString('ko-KR', {
  year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
});

export default function DepositEmpPage() {
  const navigate = useNavigate();
  const [requestOpen, setRequestOpen] = useState(false);
  const [balance, setBalance] = useState(0);
  const [histories, setHistories] = useState([]);
  const [loading, setLoading] = useState(true);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);

  const loadDeposit = useCallback((pg) => {
    setLoading(true);
    getMyDepositHistory(pg, PAGE_SIZE)
      .then((data) => {
        setBalance(data?.currentBalance ?? 0);
        setHistories(data?.histories?.content || []);
        setTotalPages(data?.histories?.totalPages || 0);
      })
      .catch(() => { /* interceptor */ })
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => {
    loadDeposit(page);
  }, [page, loadDeposit]);

  return (
    <div className="space-y-6 max-w-7xl mx-auto">
      <div>
        <h2 className="text-xl font-bold text-slate-800">매장 예치금</h2>
        <p className="text-sm text-slate-500 mt-0.5">
          매장 예치금 잔액과 결제·충전 이력을 확인합니다. 충전은 점주가 신청하고 본사가 승인한 뒤 반영됩니다.
        </p>
      </div>

      <div className="bg-gradient-to-r from-indigo-900 to-indigo-700 rounded-2xl shadow-lg p-8 relative overflow-hidden">
        <div className="relative z-10 flex flex-col sm:flex-row items-start sm:items-center justify-between gap-4">
          <div>
            <p className="text-indigo-200 text-sm font-medium mb-1">사용 가능한 예치금 잔액</p>
            <div className="flex items-baseline gap-2">
              <span className="text-4xl font-extrabold text-white tracking-tight">
                {Number(balance).toLocaleString('ko-KR')}
              </span>
              <span className="text-lg font-medium text-indigo-200">원</span>
            </div>
            <p className="text-xs text-indigo-100/80 mt-3">
              잔액이 부족하면 점주에게 충전을 요청해 주세요. 점주가 카드로 바로 충전하거나 본사에 신청해 승인되면 반영됩니다.
            </p>
            <div className="mt-4 flex flex-wrap items-center gap-x-5 gap-y-3">
              <button type="button" onClick={() => setRequestOpen(true)}
                className="px-5 py-2.5 text-sm font-semibold rounded-full bg-white text-slate-900 hover:bg-slate-100">
                점주에게 충전 요청
              </button>
              <Link to="/emp/deposit/requests" className="text-sm text-white underline underline-offset-4">충전 요청 내역 보기</Link>
            </div>
          </div>
          <div className="w-16 h-16 bg-white/10 rounded-full items-center justify-center backdrop-blur-sm border border-white/10 hidden sm:flex">
            <svg className="w-8 h-8 text-indigo-200" fill="none" viewBox="0 0 24 24" strokeWidth="1.5" stroke="currentColor">
              <path strokeLinecap="round" strokeLinejoin="round" d="M21 12a2.25 2.25 0 00-2.25-2.25H15a3 3 0 11-6 0H5.25A2.25 2.25 0 003 12m18 0v6a2.25 2.25 0 01-2.25 2.25H5.25A2.25 2.25 0 013 18v-6m18 0V9M3 12V9m18 0a2.25 2.25 0 00-2.25-2.25H5.25A2.25 2.25 0 003 9m18 0V6a2.25 2.25 0 00-2.25-2.25H5.25A2.25 2.25 0 003 6v3" />
            </svg>
          </div>
        </div>
      </div>

      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-6 py-5 border-b border-slate-100 flex justify-between items-center bg-slate-50/50">
          <div>
            <h3 className="font-bold text-slate-800">거래 내역</h3>
            <p className="text-xs text-slate-500 mt-0.5">한 줄을 누르면 결제·환불·충전이 어떻게 이루어졌는지 자세히 볼 수 있습니다.</p>
          </div>
          <button onClick={() => loadDeposit(page)} className="text-slate-400 hover:text-indigo-600 transition-colors p-1 rounded hover:bg-slate-100">
            <svg className="w-4 h-4" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor">
              <path strokeLinecap="round" strokeLinejoin="round" d="M16.023 9.348h4.992v-.001M2.985 19.644v-4.992m0 0h4.992m-4.993 0l3.181 3.183a8.25 8.25 0 0013.803-3.7M4.031 9.865a8.25 8.25 0 0113.803-3.7l3.181 3.182m0-4.991v4.99" />
            </svg>
          </button>
        </div>

        {loading && histories.length === 0 ? (
          <div className="flex justify-center py-20"><Spinner size="lg" /></div>
        ) : histories.length === 0 ? (
          <EmptyState message="예치금 거래 내역이 없습니다." />
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200">
              <thead className="bg-slate-50">
                <tr>
                  <th className="hidden sm:table-cell px-3 sm:px-5 py-3 text-left text-[11px] font-semibold text-slate-500">거래 일시</th>
                  <th className="px-3 sm:px-5 py-3 text-center text-[11px] font-semibold text-slate-500 whitespace-nowrap">구분</th>
                  <th className="px-3 sm:px-5 py-3 text-left text-[11px] font-semibold text-slate-500">상세 내용</th>
                  <th className="hidden sm:table-cell px-3 sm:px-5 py-3 text-left text-[11px] font-semibold text-slate-500">요청자</th>
                  <th className="px-3 sm:px-5 py-3 text-right text-[11px] font-semibold text-slate-500">금액</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 bg-white">
                {histories.map((item) => (
                  <tr key={item.id} onClick={() => navigate(`/emp/deposit/history/${item.id}`)} className="cursor-pointer hover:bg-indigo-50/30 transition-colors">
                    <td className="hidden sm:table-cell px-3 sm:px-5 py-4 text-sm text-slate-500 whitespace-nowrap">{dateTime(item.createdAt)}</td>
                    <td className="px-3 sm:px-5 py-4 text-center"><TransactionTypeBadge type={item.type} /></td>
                    <td className="px-3 sm:px-5 py-4 text-sm text-slate-800 font-medium break-keep">
                      <Link to={`/emp/deposit/history/${item.id}`} onClick={(e) => e.stopPropagation()} className="hover:text-indigo-700 hover:underline">{item.description || '상세 보기'}</Link>
                      <span className="sm:hidden block mt-1 text-xs font-normal text-slate-500">{item.requester}<br />{dateTime(item.createdAt)}</span>
                    </td>
                    <td className="hidden sm:table-cell px-3 sm:px-5 py-4 text-sm text-slate-600 whitespace-nowrap">{item.requester}</td>
                    <td className="px-3 sm:px-5 py-4 text-right text-sm whitespace-nowrap"><SignedAmount type={item.type} amount={item.amount} /></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div className="flex justify-center">
        <Pagination page={page} totalPages={totalPages} onPageChange={setPage} />
      </div>

      {requestOpen && (
        <DepositRequestModal balance={balance} onClose={() => setRequestOpen(false)}
          onSent={() => {
            Toast.success('점주에게 충전 요청을 보냈습니다.');
            navigate('/emp/deposit/requests');
          }} />
      )}
    </div>
  );
}
