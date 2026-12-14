import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { cancelEmpOrder, getEmpOrders } from '../api/orderEmpApi';
import EmptyState from '../components/common/EmptyState';
import Pagination from '../components/common/Pagination';
import PersonName from '../components/common/PersonName';
import PillTabs from '../components/common/PillTabs';
import Spinner from '../components/common/Spinner';
import DeliveryStatusIcon from '../components/delivery/DeliveryStatusIcon';
import DueDateText from '../components/order/DueDateText';
import { confirmDialog } from '../utils/dialog';
import { isOrderOpen, storeOrderStatus } from '../utils/orderStatus';
import { Toast } from '../utils/toast';

const PAGE_SIZE = 10;
const TABS = [{ key: 'store', label: '매장 전체 발주' }, { key: 'mine', label: '내 발주' }];
const EMPTY = { content: [], totalPages: 0, totalElements: 0 };

/** 점주가 승인하기 전의 내 기안만 취소할 수 있다. 상세는 조회만 하므로 목록에서 한다 */
async function cancelDraft(order) {
  const ok = await confirmDialog(`발주 기안 #${order.orderRequestId}을 취소할까요?`, {
    title: '발주 기안 취소',
    details: [
      { label: '품목', value: order.representativeItemName },
      { label: '발주 금액', value: `${(order.totalPrice ?? 0).toLocaleString('ko-KR')}원`, strong: true },
    ],
    notes: ['점주가 아직 승인하지 않은 기안이라 돈은 빠지지 않았습니다.', '취소하면 점주에게 알림이 가고, 되돌릴 수 없습니다. 필요하면 장바구니에서 다시 신청해 주세요.'],
    confirmLabel: '기안 취소',
    cancelLabel: '닫기',
    danger: true,
  });
  if (!ok) return false;
  try {
    await cancelEmpOrder(order.orderRequestId);
    Toast.success('발주 기안을 취소했습니다.');
  } catch { /* 그사이 점주가 승인했으면 목록을 다시 불러온다 (문구는 인터셉터가 보여 준다) */ }
  return true;
}

/** 직원 발주 내역 (/emp/orders). 우리 매장 발주 전체가 기본이고, 내 발주만 모아 볼 수 있다. 줄을 누르면 발주 상세로 간다 */
export default function OrderEmpPage() {
  const navigate = useNavigate();
  // 탭과 쪽은 주소에 둔다: 상세를 보고 뒤로 와도 보던 목록 그대로다
  const [params, setParams] = useSearchParams();
  const view = params.get('view') === 'mine' ? 'mine' : 'store';
  const page = Math.max(0, Math.floor(Number(params.get('page'))) || 0);
  const [data, setData] = useState(EMPTY);
  const [loading, setLoading] = useState(true);
  const latest = useRef(0);   // 탭·쪽을 빠르게 바꿀 때 늦게 온 앞의 응답이 덮지 않게 한다
  const go = (v, pg) => setParams({ ...(v === 'mine' && { view: v }), ...(pg > 0 && { page: String(pg) }) });

  const load = useCallback((v, pg) => {
    const seq = ++latest.current;
    setLoading(true);
    getEmpOrders({ mine: v === 'mine', page: pg, size: PAGE_SIZE })
      .then((res) => { if (seq === latest.current) setData({ content: res?.content || [], totalPages: res?.totalPages || 0, totalElements: res?.totalElements || 0 }); })
      .catch(() => { if (seq === latest.current) setData(EMPTY); })
      .finally(() => { if (seq === latest.current) setLoading(false); });
  }, []);

  useEffect(() => { load(view, page); }, [load, view, page]);

  const td = 'px-4 py-3.5 align-middle';
  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div>
        <h2 className="text-xl font-bold text-slate-800">발주 내역</h2>
        <p className="mt-1 text-sm text-slate-600">
          {view === 'mine' ? '내가 신청한 발주입니다.' : '우리 매장에서 신청한 모든 발주입니다.'} 줄을 누르면 상세가 열리고, 배송 조회도 할 수 있습니다.
          {data.totalElements > 0 && <b className="ml-2 text-indigo-700">총 {data.totalElements.toLocaleString()}건</b>}
        </p>
      </div>

      <PillTabs label="발주 내역 종류" tabs={TABS} value={view} onChange={(v) => go(v, 0)} />

      {data.content.length === 0 ? (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm">
          {loading ? <div className="py-20 flex justify-center"><Spinner size="lg" /></div>
            : <EmptyState message={view === 'mine' ? '내가 신청한 발주가 없습니다.' : '우리 매장의 발주가 없습니다.'} />}
        </div>
      ) : (
        <div aria-busy={loading} className={`space-y-4 transition-opacity ${loading ? 'opacity-50 pointer-events-none' : ''}`}>
          <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-x-auto">
            <table className="min-w-full">
              <thead className="bg-slate-50">
                <tr>
                  {['주문번호', '배송', '대표 품목', view === 'store' && '신청자', '금액', '신청일시', '상태', ''].filter((h) => h !== false).map((h) => (
                    <th key={h} className="px-4 py-3 text-left text-xs font-semibold text-slate-500 whitespace-nowrap">{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {data.content.map((order) => {
                  const badge = storeOrderStatus(order.status, 'emp');
                  const href = `/emp/orders/${order.orderRequestId}`;
                  return (
                    <tr key={order.orderRequestId} onClick={() => navigate(href)} className="cursor-pointer hover:bg-indigo-50/40 transition-colors">
                      <td className={td}>
                        <Link to={href} onClick={(e) => e.stopPropagation()} aria-label={`발주 #${order.orderRequestId} 상세`}
                          className="text-sm font-bold text-indigo-700 hover:underline underline-offset-4">#{order.orderRequestId}</Link>
                      </td>
                      <td className={td}><DeliveryStatusIcon status={order.deliveryStatus} /></td>
                      <td className={`${td} min-w-[170px] text-sm font-semibold text-slate-800`}>{order.representativeItemName}</td>
                      {view === 'store' && (
                        <td className={`${td} text-sm text-slate-700 whitespace-nowrap`}>
                          <PersonName name={order.employeeName} />{order.mine && <span className="ml-1 text-xs font-semibold text-indigo-700">(나)</span>}
                        </td>
                      )}
                      <td className={`${td} text-sm font-semibold text-slate-900 tabular-nums whitespace-nowrap`}>{Number(order.totalPrice || 0).toLocaleString('ko-KR')}원</td>
                      <td className={`${td} text-xs text-slate-600 whitespace-nowrap`}>{order.requestDate ? <>{new Date(order.requestDate).toLocaleDateString('ko-KR')}<br />{new Date(order.requestDate).toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit' })}</> : '-'}</td>
                      <td className={td}>
                        <span className={`inline-block px-2.5 py-1 rounded-full text-xs font-semibold whitespace-nowrap ${badge.cls}`}>{badge.label}</span>
                        <DueDateText date={order.deliveryDueDate} open={isOrderOpen(order.status)} inList />
                      </td>
                      <td className={`${td} text-right`}>
                        {order.mine && order.status === 'REQUESTED' && (
                          <button type="button" onClick={async (e) => { e.stopPropagation(); if (await cancelDraft(order)) load(view, page); }}
                            className="px-3 py-1.5 text-xs font-semibold rounded-lg border border-rose-200 text-rose-700 hover:bg-rose-50 whitespace-nowrap">
                            기안 취소
                          </button>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <Pagination page={page} totalPages={data.totalPages} onPageChange={(p) => { go(view, p); window.scrollTo({ top: 0, behavior: 'smooth' }); }} />
        </div>
      )}
    </div>
  );
}
