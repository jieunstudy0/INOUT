import { useState, useEffect, useCallback } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { getCardCancels } from '../../../api/adminDepositApi';
import Spinner from '../../../components/common/Spinner';
import EmptyState from '../../../components/common/EmptyState';
import PillTabs from '../../../components/common/PillTabs';
import { CardCancelStatusBadge, DepositPageHeader, Pagination } from '../../../components/deposit/DepositShared';

const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;
const when = (t) => (t ? new Date(t).toLocaleString('ko-KR') : '-');

/**
 * 본사 — 카드 충전 취소 요청 목록. 점주가 카드로 충전한 돈을 원래 카드로 돌려 달라고 한 요청들이다.
 * 돈이 걸린 처리라 여기서는 보기만 하고, 승인·반려·다시 요청은 상세(/admin/deposit/card-cancels/:id)에서
 * 원래 결제·매장 잔액·처리 과정을 본 뒤 한다 ({@link CardCancelDetailAdmPage}).
 */
export default function CardCancelsAdmPage() {
  const [params, setParams] = useSearchParams();
  const status = params.get('status') ?? 'REQUESTED';
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const navigate = useNavigate();

  const load = useCallback(() => {
    setLoading(true);
    getCardCancels({ status: status || undefined, page, size: 20 })
      .then(setData)
      .catch(() => setData(null))
      .finally(() => setLoading(false));
  }, [status, page]);

  useEffect(() => { load(); }, [load]);

  const items = data?.items?.content || [];
  const tabs = [
    { key: 'REQUESTED', label: '승인 대기', count: data?.requestedCount || 0 },
    { key: 'CANCELLING', label: '카드 취소 중', count: data?.cancellingCount || 0 },
    { key: '', label: '전체' },
  ];
  const changeTab = (key) => { setPage(0); setParams(key === 'REQUESTED' ? {} : { status: key || '' }); };

  return (
    <div className="space-y-6">
      <DepositPageHeader title="카드 충전 취소"
        description="점주가 카드로 충전한 돈을 원래 카드로 돌려 달라는 요청입니다. 승인하면 매장 예치금에서 빼고 카드 결제를 그 금액만큼 취소합니다.">
        <button type="button" onClick={load}
          className="self-start sm:self-auto px-4 py-2 text-sm rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">
          새로고침
        </button>
      </DepositPageHeader>

      <PillTabs tabs={tabs} value={status} onChange={changeTab} label="취소 요청 상태" />

      {status === 'CANCELLING' && items.length > 0 && (
        <p className="text-sm text-slate-600 bg-indigo-50 rounded-[10px] px-4 py-3 break-keep">
          결제사에서 취소 결과를 받지 못한 요청입니다. 예치금은 이미 빠졌으니 상세에서 [다시 요청]을 눌러 카드 취소를 마무리해 주세요.
        </p>
      )}

      {loading ? (
        <div className="py-16 flex justify-center"><Spinner size="lg" /></div>
      ) : items.length === 0 ? (
        <EmptyState message={status === 'REQUESTED' ? '승인을 기다리는 취소 요청이 없습니다.' : '취소 요청이 없습니다.'} />
      ) : (
        <div className="bg-white rounded-2xl border border-slate-200 overflow-hidden">
          <div className="relative overflow-x-auto">
            <table className="min-w-full text-sm">
              <thead className="bg-indigo-50/60 text-xs text-slate-600">
                <tr>
                  <th className="px-4 py-3 text-left font-semibold">요청</th>
                  <th className="px-4 py-3 text-left font-semibold">원래 카드 결제</th>
                  <th className="px-4 py-3 text-left font-semibold">사유</th>
                  <th className="px-4 py-3 text-right font-semibold">돌려줄 금액</th>
                  <th className="px-4 py-3 text-right font-semibold">매장 예치금</th>
                  <th className="px-4 py-3 text-left font-semibold">상태</th>
                  <th className="px-4 py-3 text-right font-semibold"><span className="sr-only">상세</span></th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {items.map((c) => {
                  const short = c.status === 'REQUESTED' && Number(c.currentBalance) < Number(c.amount);
                  return (
                    <tr key={c.id} onClick={() => navigate(`/admin/deposit/card-cancels/${c.id}`)}
                      className="align-top cursor-pointer hover:bg-slate-50">
                      <td className="px-4 py-3 whitespace-nowrap">
                        <span className="font-semibold text-slate-800">#{c.id} {c.storeName}</span>
                        <span className="block text-xs text-slate-500 mt-0.5">{c.requesterName} · {when(c.createdAt)}</span>
                      </td>
                      <td className="px-4 py-3 whitespace-nowrap text-slate-700">
                        <span className="tabular-nums">{won(c.chargeAmount)}</span>
                        <span className="block text-xs text-slate-500 mt-0.5">{c.cardNumber || '카드'} · {c.approvedAt ? new Date(c.approvedAt).toLocaleDateString('ko-KR') : '-'}</span>
                        {Number(c.chargeCancelledAmount) > 0 && (
                          <span className="block text-xs text-slate-500">이미 취소 {won(c.chargeCancelledAmount)}</span>
                        )}
                      </td>
                      <td className="px-4 py-3 text-slate-700 min-w-[14rem] max-w-sm whitespace-pre-line break-keep">
                        {c.reason}
                        {c.rejectReason && <span className="block mt-1 text-xs text-slate-500">반려 사유: {c.rejectReason}</span>}
                        {c.failMessage && <span className="block mt-1 text-xs text-slate-500">결제사: {c.failMessage}</span>}
                      </td>
                      <td className="px-4 py-3 text-right font-semibold text-slate-900 tabular-nums whitespace-nowrap">{won(c.amount)}</td>
                      <td className="px-4 py-3 text-right tabular-nums whitespace-nowrap">
                        <span className={short ? 'font-semibold text-slate-900' : 'text-slate-600'}>{won(c.currentBalance)}</span>
                        {short && <span className="block text-xs text-slate-500 mt-0.5">잔액 부족 · 승인 불가</span>}
                      </td>
                      <td className="px-4 py-3 whitespace-nowrap">
                        <CardCancelStatusBadge status={c.status} />
                        {c.processedAt && <span className="block text-xs text-slate-500 mt-1">{c.processorName ? `${c.processorName} · ` : ''}{when(c.processedAt)}</span>}
                      </td>
                      <td className="px-4 py-3 text-right whitespace-nowrap">
                        <button type="button" onClick={(e) => { e.stopPropagation(); navigate(`/admin/deposit/card-cancels/${c.id}`); }}
                          className={`px-3 py-1.5 text-xs font-semibold rounded-full ${c.status === 'REQUESTED' || c.status === 'CANCELLING'
                            ? 'bg-indigo-600 text-white hover:bg-indigo-700' : 'border border-slate-300 text-slate-700 hover:bg-slate-50'}`}>
                          {c.status === 'REQUESTED' ? '검토하기 →' : c.status === 'CANCELLING' ? '마무리하기 →' : '상세 보기 →'}
                        </button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <div className="px-5 pb-5">
            <Pagination page={page} totalPages={data?.items?.totalPages || 0} onPageChange={setPage} />
          </div>
        </div>
      )}
    </div>
  );
}
