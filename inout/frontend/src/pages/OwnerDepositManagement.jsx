import { useState, useEffect, useCallback } from 'react';
import { Link, useLocation, useNavigate, useOutletContext, useSearchParams } from 'react-router-dom';
import {
  getOwnerDepositHistory,
  getOwnerChargeRequests,
} from '../api/depositOwnerApi';
import ChargeModal from '../components/deposit/ChargeModal';
import CardChargeHistory from '../components/deposit/CardChargeHistory';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import { dispatchHeaderRefresh } from '../utils/headerSync';
import { ChargeStatusBadge, Pagination, SignedAmount, TransactionTypeBadge } from '../components/deposit/DepositShared';

const PAGE_SIZE = 10;

export default function OwnerDepositManagement() {
  const { refreshSummary } = useOutletContext() || {};
  const navigate = useNavigate();
  const [balance, setBalance] = useState(0);
  const [histories, setHistories] = useState([]);
  const [charges, setCharges] = useState([]);
  const [loading, setLoading] = useState(true);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  // 수정 요청(직원의 예치금 충전 요청)에서 /owner/deposit?charge=금액 으로 오면 신청 창을 바로 연다
  const [searchParams, setSearchParams] = useSearchParams();
  const prefillAmount = Math.max(0, Number(searchParams.get('charge')) || 0);
  const prefillRequestId = Number(searchParams.get('request')) || null;
  const location = useLocation();
  const prefillReason = location.state?.reason || '';
  const prefillRequester = location.state?.requesterName || '';
  const [chargeOpen, setChargeOpen] = useState(prefillAmount > 0);
  const closeCharge = () => {
    setChargeOpen(false);
    if (prefillAmount > 0) setSearchParams({}, { replace: true });
  };

  const load = useCallback((pg) => {
    setLoading(true);
    Promise.all([
      getOwnerDepositHistory(pg, PAGE_SIZE),
      getOwnerChargeRequests(),
    ])
      .then(([deposit, chargeList]) => {
        setBalance(deposit?.currentBalance ?? 0);
        setHistories(deposit?.histories?.content || []);
        setTotalPages(deposit?.histories?.totalPages || 0);
        setCharges(Array.isArray(chargeList) ? chargeList : []);
      })
      .catch(() => { /* interceptor */ })
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => { load(page); }, [page, load]);

  const handleChargeSuccess = () => {
    setPage(0);
    load(0);
    refreshSummary?.();
    dispatchHeaderRefresh({ role: 'OWNER' });
  };

  return (
    <div className="space-y-6 max-w-7xl mx-auto">
      <div className="flex items-start justify-between gap-3 flex-wrap">
        <div>
          <h2 className="text-xl font-bold text-slate-800">예치금/결제 관리</h2>
          <p className="text-sm text-slate-500 mt-0.5">
            매장 예치금 잔액·이력을 확인하고, 카드로 바로 충전하거나 본사에 충전을 신청합니다.
          </p>
        </div>
        <button
          onClick={() => setChargeOpen(true)}
          className="px-4 py-2.5 text-sm font-bold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700 shadow-sm"
        >
          충전하기
        </button>
      </div>

      <div className="bg-gradient-to-r from-indigo-900 to-indigo-700 rounded-2xl shadow-lg p-8 relative overflow-hidden">
        <p className="text-indigo-200 text-sm font-medium mb-1">매장 예치금 잔액</p>
        <div className="flex items-baseline gap-2">
          <span className="text-4xl font-extrabold text-white tracking-tight">{Number(balance).toLocaleString('ko-KR')}</span>
          <span className="text-lg font-medium text-indigo-200">원</span>
        </div>
      </div>

      <section className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-100">
          <h3 className="text-sm font-bold text-slate-800">거래 내역</h3>
          <p className="text-xs text-slate-500 mt-0.5">한 줄을 누르면 결제·환불·충전이 어떻게 이루어졌는지 자세히 볼 수 있습니다.</p>
        </div>
        {loading ? (
          <div className="p-10 flex justify-center"><Spinner /></div>
        ) : histories.length === 0 ? (
          <div className="p-6"><EmptyState title="거래 내역이 없습니다." /></div>
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full text-sm">
              <thead className="bg-indigo-50/60 text-xs text-slate-600">
                <tr>
                  <th className="px-4 py-2.5 text-left font-semibold">유형</th>
                  <th className="px-4 py-2.5 text-left font-semibold">설명</th>
                  <th className="hidden sm:table-cell px-4 py-2.5 text-left font-semibold">요청자</th>
                  <th className="px-4 py-2.5 text-right font-semibold">금액</th>
                  <th className="hidden sm:table-cell px-4 py-2.5 text-right font-semibold">일시</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {histories.map((h) => (
                  <tr key={h.id} onClick={() => navigate(`/owner/deposit/history/${h.id}`)} className="cursor-pointer hover:bg-indigo-50/30">
                    <td className="px-4 py-3"><TransactionTypeBadge type={h.type} /></td>
                    <td className="px-4 py-3 text-slate-600 break-keep">
                      <Link to={`/owner/deposit/history/${h.id}`} onClick={(e) => e.stopPropagation()} className="hover:text-indigo-700 hover:underline">{h.description || '상세 보기'}</Link>
                      <span className="sm:hidden block mt-1 text-xs text-slate-500">
                        {h.requester}<br />{h.createdAt ? new Date(h.createdAt).toLocaleString('ko-KR') : '-'}
                      </span>
                    </td>
                    <td className="hidden sm:table-cell px-4 py-3 text-slate-600 whitespace-nowrap">{h.requester}</td>
                    <td className="px-4 py-3 text-right whitespace-nowrap"><SignedAmount type={h.type} amount={h.amount} /></td>
                    <td className="hidden sm:table-cell px-4 py-3 text-right text-slate-500 text-xs">
                      {h.createdAt ? new Date(h.createdAt).toLocaleString('ko-KR') : '-'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <div className="px-5 pb-5">
          <Pagination page={page} totalPages={totalPages} onPageChange={setPage} />
        </div>
      </section>

      <CardChargeHistory balance={balance} />

      <section className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-100">
          <h3 className="text-sm font-bold text-slate-800">충전 신청 내역</h3>
        </div>
        {charges.length === 0 ? (
          <div className="p-6"><EmptyState title="충전 신청 내역이 없습니다." /></div>
        ) : (
          <div className="overflow-x-auto">
            <table className="min-w-full text-sm">
              <thead className="bg-indigo-50/60 text-xs text-slate-600">
                <tr>
                  <th className="px-4 py-2.5 text-left font-semibold">신청번호</th>
                  <th className="px-4 py-2.5 text-right font-semibold">금액</th>
                  <th className="px-4 py-2.5 text-left font-semibold">사유</th>
                  <th className="px-4 py-2.5 text-left font-semibold">상태</th>
                  <th className="px-4 py-2.5 text-right font-semibold">신청일</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {charges.map((c) => (
                  <tr key={c.id}>
                    <td className="px-4 py-3 font-semibold text-slate-800">#{c.id}</td>
                    <td className="px-4 py-3 text-right tabular-nums">
                      {/* 본사가 금액을 바꿔 승인(조건부 승인)했으면 신청 금액을 지우고 받은 금액을 보여 준다 */}
                      {c.approvedAmount != null && c.approvedAmount !== c.amount ? (
                        <>
                          <span className="block text-xs text-slate-400 line-through">{Number(c.amount || 0).toLocaleString('ko-KR')}원</span>
                          <span className="font-bold text-indigo-700">{Number(c.approvedAmount).toLocaleString('ko-KR')}원</span>
                        </>
                      ) : (
                        <span className="font-bold">{Number(c.amount || 0).toLocaleString('ko-KR')}원</span>
                      )}
                    </td>
                    <td className="px-4 py-3 text-slate-700 max-w-xs whitespace-pre-line break-keep">{c.reason || '-'}</td>
                    <td className="px-4 py-3">
                      <ChargeStatusBadge status={c.status} />
                      {c.status === 'REJECTED' && c.rejectReason && (
                        <p className="mt-1 text-xs text-slate-600 break-keep">반려 사유: {c.rejectReason}</p>
                      )}
                      {c.status === 'APPROVED' && c.adjustReason && (
                        <p className="mt-1 text-xs text-indigo-700 break-keep">조정 승인: {c.adjustReason}</p>
                      )}
                    </td>
                    <td className="px-4 py-3 text-right text-xs text-slate-500">{c.requestDate ? new Date(c.requestDate).toLocaleString('ko-KR') : '-'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <ChargeModal key={`${prefillAmount}-${prefillRequestId}`} open={chargeOpen} initialAmount={prefillAmount}
        initialReason={prefillReason} changeRequestId={prefillRequestId} requesterName={prefillRequester} balance={balance}
        onClose={closeCharge} onSuccess={handleChargeSuccess} />
    </div>
  );
}
