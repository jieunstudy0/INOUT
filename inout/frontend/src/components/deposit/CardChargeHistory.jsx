import { useState, useEffect, useCallback } from 'react';
import { getOwnerCardCharges, withdrawCardCancel } from '../../api/cardChargeApi';
import Spinner from '../common/Spinner';
import EmptyState from '../common/EmptyState';
import CardCancelModal from './CardCancelModal';
import { CardCancelStatusBadge } from './DepositShared';
import { confirmDialog } from '../../utils/dialog';
import { Toast } from '../../utils/toast';

const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;

/**
 * 점주 예치금 화면의 [카드 충전 내역]. 결제 건마다 취소한 금액·남은 금액과 취소 요청 결과를 보여 주고,
 * [취소 요청]으로 원래 카드로 돌려받기를 요청한다 (본사 승인 뒤 처리).
 * 카드 충전은 결제 화면을 다녀오므로, 돌아오면 이 화면이 새로 열리며 다시 불러온다.
 * 취소 요청·거두기는 돈을 움직이지 않아 이 목록만 다시 불러온다.
 */
export default function CardChargeHistory({ balance }) {
  const [charges, setCharges] = useState([]);
  const [loading, setLoading] = useState(true);
  const [target, setTarget] = useState(null);

  const load = useCallback(() => {
    setLoading(true);
    getOwnerCardCharges()
      .then((data) => setCharges(Array.isArray(data) ? data : []))
      .catch(() => setCharges([]))
      .finally(() => setLoading(false));
  }, []);

  useEffect(() => { load(); }, [load]);

  const withdraw = async (cancel) => {
    const ok = await confirmDialog('이 취소 요청을 거둘까요?', {
      title: '취소 요청 거두기',
      details: [{ label: '요청 금액', value: won(cancel.amount), strong: true }],
      notes: ['거두면 본사에 간 요청이 없어집니다. 돈은 움직이지 않습니다.'],
      confirmLabel: '요청 거두기',
      danger: false,
    });
    if (!ok) return;
    try {
      await withdrawCardCancel(cancel.id);
      Toast.success('취소 요청을 거뒀습니다.');
      load();
    } catch { /* toast */ }
  };

  return (
    <section className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
      <div className="px-5 py-4 border-b border-slate-100">
        <h3 className="text-sm font-bold text-slate-800">카드 충전 내역</h3>
        <p className="text-xs text-slate-500 mt-0.5">잘못 충전했으면 [취소 요청]으로 결제한 카드로 돌려받을 수 있습니다. 본사가 승인하면 처리됩니다.</p>
      </div>
      {loading ? (
        <div className="p-10 flex justify-center"><Spinner /></div>
      ) : charges.length === 0 ? (
        <div className="p-6"><EmptyState title="카드로 충전한 내역이 없습니다." /></div>
      ) : (
        <div className="overflow-x-auto">
          <table className="min-w-full text-sm">
            <thead className="bg-indigo-50/60 text-xs text-slate-600">
              <tr>
                <th className="px-4 py-2.5 text-left font-semibold">결제일</th>
                <th className="hidden sm:table-cell px-4 py-2.5 text-left font-semibold">카드</th>
                <th className="px-4 py-2.5 text-right font-semibold">결제 금액</th>
                <th className="px-4 py-2.5 text-right font-semibold">취소한 금액</th>
                <th className="px-4 py-2.5 text-left font-semibold">취소 요청</th>
                <th className="px-4 py-2.5 text-right font-semibold"><span className="sr-only">처리</span></th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {charges.map((c) => {
                const latest = c.cancels?.[0];
                const fullyCancelled = Number(c.cancellableAmount) <= 0;
                return (
                  <tr key={c.orderId} className="align-top">
                    <td className="px-4 py-3 text-slate-700 whitespace-nowrap">
                      {c.approvedAt ? new Date(c.approvedAt).toLocaleString('ko-KR') : '-'}
                      <span className="block text-[11px] text-slate-400 mt-0.5">{c.orderId}</span>
                    </td>
                    <td className="hidden sm:table-cell px-4 py-3 text-slate-600 whitespace-nowrap">
                      {c.cardNumber || c.method || '-'}
                      {c.receiptUrl && (
                        <a href={c.receiptUrl} target="_blank" rel="noreferrer" className="block text-xs text-indigo-700 underline underline-offset-2 mt-0.5">영수증</a>
                      )}
                    </td>
                    <td className="px-4 py-3 text-right font-semibold tabular-nums whitespace-nowrap">{won(c.amount)}</td>
                    <td className="px-4 py-3 text-right tabular-nums whitespace-nowrap text-slate-600">
                      {Number(c.cancelledAmount) > 0 ? `−${won(c.cancelledAmount)}` : '-'}
                    </td>
                    <td className="px-4 py-3 min-w-[12rem]">
                      {latest ? (
                        <div className="space-y-1">
                          <div className="flex items-center gap-2">
                            <CardCancelStatusBadge status={latest.status} />
                            <span className="text-xs text-slate-600 tabular-nums">{won(latest.amount)}</span>
                          </div>
                          {latest.status === 'REJECTED' && latest.rejectReason && (
                            <p className="text-xs text-slate-600 break-keep">반려 사유: {latest.rejectReason}</p>
                          )}
                          {latest.status === 'FAILED' && latest.failMessage && (
                            <p className="text-xs text-slate-600 break-keep">{latest.failMessage} 예치금은 그대로입니다.</p>
                          )}
                          {latest.status === 'CANCELLING' && (
                            <p className="text-xs text-slate-500 break-keep">예치금에서 빠졌고 카드 취소를 마무리하는 중입니다.</p>
                          )}
                        </div>
                      ) : <span className="text-xs text-slate-400">-</span>}
                    </td>
                    <td className="px-4 py-3 text-right whitespace-nowrap">
                      {latest?.status === 'REQUESTED' ? (
                        <button type="button" onClick={() => withdraw(latest)}
                          className="px-3 py-1.5 text-xs font-semibold rounded-full border border-slate-300 text-slate-700 hover:bg-slate-50">
                          요청 거두기
                        </button>
                      ) : fullyCancelled ? (
                        <span className="text-xs text-slate-400">전액 취소됨</span>
                      ) : !c.cancelPending && (
                        <button type="button" onClick={() => setTarget(c)}
                          className="px-3 py-1.5 text-xs font-semibold rounded-full border border-indigo-300 text-indigo-700 hover:bg-indigo-50">
                          취소 요청
                        </button>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
      {target && (
        <CardCancelModal charge={target} balance={balance} onClose={() => setTarget(null)}
          onSuccess={load} />
      )}
    </section>
  );
}
