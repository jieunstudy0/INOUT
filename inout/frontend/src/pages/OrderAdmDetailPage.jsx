import { useState, useEffect, useCallback } from 'react';
import { Navigate, useParams, useNavigate } from 'react-router-dom';
import { getDetail, approveOrder, rejectOrder } from '../api/orderAdmApi.js';
import { getDeliveryByOrder, generateWaybill, startShipping } from '../api/deliveryApi';
import { Toast } from '../utils/toast';
import { isStaleDataError } from '../utils/resultCodes';
import { confirmDialog } from '../utils/dialog';
import ModalFrame, { ModalSummary, ModalNotes, ModalButtons } from '../components/common/ModalFrame';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import DeliveryTrackingModal from '../components/delivery/DeliveryTrackingModal';
import PersonName from '../components/common/PersonName';
import DueDateText from '../components/order/DueDateText';
import ItemDecisionModal from '../components/order/ItemDecisionModal';
import OrderDetailLayout from '../components/order/OrderDetailLayout';
import ReasonField from '../components/order/ReasonField';
import { isOrderOpen } from '../utils/orderStatus';

const ORDER_STATUS_MAP = {
  REQUESTED: { label: '직원 기안', cls: 'bg-slate-100 text-slate-600'    },
  ORDERED:   { label: '본사 승인 대기', cls: 'bg-blue-100 text-blue-700' },
  APPROVED:  { label: '최종 승인', cls: 'bg-emerald-100 text-emerald-700'},
  PAID:      { label: '본사 승인 대기', cls: 'bg-blue-100 text-blue-700' },
  PARTIAL:   { label: '부분 처리', cls: 'bg-amber-100 text-amber-700'    },
  COMPLETED: { label: '최종 승인', cls: 'bg-emerald-100 text-emerald-700'},
  REJECTED:  { label: '반려됨',   cls: 'bg-rose-100 text-rose-700'      },
  CANCELLED: { label: '취소됨',   cls: 'bg-slate-100 text-slate-500'    },
};

/** 배송은 본사 승인 뒤에만 생긴다. 그 전에는 묻지 않는다 (없으면 "배송 정보를 찾을 수 없습니다"가 떴다) */
const HAS_DELIVERY_STATUSES = ['APPROVED', 'PARTIAL', 'COMPLETED'];

const DELIVERY_STATUS_LABEL = { READY: '배송 준비', SHIPPING: '배송 중', COMPLETED: '배송 완료' };

const DETAIL_STATUS_MAP = {
  WAITING:  { label: '처리 전', cls: 'bg-slate-100 text-slate-600'    },
  APPROVED: { label: '승인',   cls: 'bg-emerald-100 text-emerald-700' },
  DELAYED:  { label: '대기',   cls: 'bg-amber-100 text-amber-700'     },
  REJECTED: { label: '반려',   cls: 'bg-rose-100 text-rose-700'        },
};

/** 본사가 아직 정할 수 있는 품목: 처리 전이거나, 사유를 남기고 대기로 둔 것 */
const isPending = (i) => i.status === 'WAITING' || i.status === 'DELAYED';

/** 품목을 승인·반려·대기로 정하는 버튼. 한 품목(작게)과 고른 여러 품목(크게)이 같은 색을 쓴다 */
const DECISIONS = [
  { status: 'APPROVED', label: '승인', cls: 'bg-emerald-50 text-emerald-700 border-emerald-200 hover:bg-emerald-100' },
  { status: 'REJECTED', label: '반려', cls: 'bg-rose-50 text-rose-700 border-rose-200 hover:bg-rose-100' },
  { status: 'DELAYED', label: '대기', cls: 'bg-amber-50 text-amber-800 border-amber-200 hover:bg-amber-100' },
];

function OrderStatusBadge({ status }) {
  const cfg = ORDER_STATUS_MAP[status] || { label: status || '-', cls: 'bg-slate-100 text-slate-600' };
  return (
    <span className={`inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-semibold ${cfg.cls}`}>
      {cfg.label}
    </span>
  );
}

function DetailStatusBadge({ status }) {
  const cfg = DETAIL_STATUS_MAP[status] || { label: status || '-', cls: 'bg-slate-100 text-slate-600' };
  return (
    <span className={`inline-flex items-center px-2 py-0.5 rounded-full text-[11px] font-semibold ${cfg.cls}`}>
      {cfg.label}
    </span>
  );
}

export default function OrderAdmDetailPage() {
  const { orderId } = useParams();
  const navigate = useNavigate();
  const [detail, setDetail]   = useState(null);
  const [loading, setLoading] = useState(true);
  const [picked, setPicked] = useState(new Set());   // 체크한 품목
  const [decision, setDecision] = useState(null);    // 품목 처리 창: { status, items } | null
  const [delivery, setDelivery] = useState(null);
  const [issuing, setIssuing] = useState(false);
  const [starting, setStarting] = useState(false);
  const [trackOpen, setTrackOpen] = useState(false);
  // 아래 내용 탭: 'items'(신청 품목) | 'delivery'(배송·운송장)
  const [tab, setTab] = useState('items');
  // 최종 처리 확인 창: 'approve' | 'reject' | null
  const [confirm, setConfirm] = useState(null);
  const [rejectText, setRejectText] = useState('');
  const [deciding, setDeciding] = useState(false);
  const loadDelivery = useCallback(() => {
    if (!orderId) return;
    getDeliveryByOrder(orderId, { silent: true })
      .then(setDelivery)
      .catch(() => setDelivery(null));
  }, [orderId]);

  const loadDetail = useCallback(() => {
    setLoading(true);
    setPicked(new Set());
    getDetail(orderId)
      .then((data) => setDetail(data))
      .catch(() => {
        navigate('/admin/orders');
      })
      .finally(() => setLoading(false));
  }, [orderId, navigate]);

  useEffect(() => { loadDetail(); }, [loadDetail]);
  const detailStatus = detail?.status;
  useEffect(() => {
    if (HAS_DELIVERY_STATUSES.includes(detailStatus)) loadDelivery();
  }, [loadDelivery, detailStatus]);

  const handleGenerateWaybill = async () => {
    if (!delivery?.deliveryId) return;
    setIssuing(true);
    try {
      const res = await generateWaybill(delivery.deliveryId);
      setDelivery(res);
      Toast.success('CJ대한통운 운송장이 발급되었습니다.');
    } catch { /* */ }
    finally { setIssuing(false); }
  };

  const handleStartShipping = async () => {
    if (!delivery?.trackingNumber) {
      Toast.warning('먼저 운송장을 발급하거나 입력해 주세요.');
      return;
    }
    const okShip = await confirmDialog('이 운송장으로 발송을 시작할까요?', {
      title: '발송 시작 확인',
      subtitle: `발주 #${orderId}`,
      details: [{ label: '택배사', value: delivery.carrier || '-' }, { label: '운송장 번호', value: delivery.trackingNumber }],
      notes: ['발송을 시작하면 매장에서 배송 조회를 할 수 있고, 배송 준비로 되돌릴 수 없습니다.'],
      confirmLabel: '발송 시작',
      danger: false,
    });
    if (!okShip) return;
    setStarting(true);
    try {
      const res = await startShipping(orderId, delivery.trackingNumber);
      setDelivery(res);
      Toast.success('배송이 시작되었습니다.');
    } catch { /* */ }
    finally { setStarting(false); }
  };

  const formatDate = (val) => {
    if (!val) return '-';
    const d = new Date(val);
    return isNaN(d) ? val : d.toLocaleString('ko-KR');
  };
  const formatCurrency = (val) =>
    val != null ? `${Number(val).toLocaleString('ko-KR')}원` : '-';

  if (loading) return <div className="flex justify-center py-32"><Spinner size="lg" /></div>;
  if (!detail) return <EmptyState message="발주 정보를 찾을 수 없습니다." />;
  // 본사가 공장·협력사에 낸 입고 요청은 발주가 아니다 (예전 링크로 들어온 경우)
  if (detail.aiSuggestedOrder) return <Navigate to={`/admin/inbound/${orderId}`} replace />;

  const isAwaitingHq = detail.status === 'ORDERED' || detail.status === 'PAID';
  // 품목을 아직 정할 수 있는 발주 (취소·반려된 발주는 이미 환불되어 품목을 바꾸지 않는다)
  const canDecide = isAwaitingHq || detail.status === 'PARTIAL';
  // 정할 품목이 남았을 때만 본사 재고가 모자란지 본다
  const checksStock = canDecide && (detail.items || []).some(isPending);
  const pendingItems = (detail.items || []).filter(isPending);
  const shortItems = checksStock
    ? pendingItems.filter((i) => i.hqStock != null && i.hqStock < (i.quantity ?? 0))
    : [];
  const countBy = (st) => (detail.items || []).filter((i) => i.status === st).length;
  const itemCount = detail.items?.length ?? 0;
  const firstItemName = detail.items?.[0]?.itemName;
  const heldCount = countBy('DELAYED');
  const pickedItems = pendingItems.filter((i) => picked.has(i.orderDetailId));
  const allPicked = pendingItems.length > 0 && pickedItems.length === pendingItems.length;
  const togglePick = (id) => setPicked((prev) => {
    const next = new Set(prev);
    if (!next.delete(id)) next.add(id);
    return next;
  });
  const statusCounts = `승인 ${countBy('APPROVED')} · 반려 ${countBy('REJECTED')} · 대기 ${heldCount} · 처리 전 ${countBy('WAITING')}`;
  const pendingTotal = pendingItems.reduce((sum, i) => sum + (i.subTotal || 0), 0);

  const notice = (() => {
    if (isAwaitingHq && heldCount > 0) {
      return `대기로 둔 품목이 ${heldCount}개 있어 한 번에 최종 승인할 수 없습니다. 아래 신청 품목에서 골라 처리해 주세요.`;
    }
    if (isAwaitingHq) {
      return shortItems.length > 0
        ? `점주가 결제한 발주입니다. 본사 재고가 모자란 품목이 ${shortItems.length}개 있어 지금은 최종 승인할 수 없습니다. 품목별로 처리하거나 입고 뒤 다시 확인해 주세요.`
        : '점주가 결제한 발주입니다. 신청 품목과 본사 재고를 확인한 뒤 오른쪽에서 최종 승인하거나 반려해 주세요.';
    }
    switch (detail.status) {
      case 'REQUESTED':
        return '매장 직원이 올린 기안입니다. 점주가 결제하면 본사 승인 대기로 넘어옵니다.';
      case 'APPROVED':
      case 'COMPLETED':
        return '최종 승인된 발주입니다. [배송 · 운송장]에서 운송장 발급과 발송을 진행해 주세요.';
      case 'PARTIAL':
        return pendingItems.length > 0 ? `일부 품목만 처리된 발주입니다. 남은 품목 ${pendingItems.length}개를 정하면 배송을 준비할 수 있습니다.` : '일부 품목만 승인한 발주입니다. [배송 · 운송장]에서 운송장 발급과 발송을 진행해 주세요.';
      case 'REJECTED':
        return '반려된 발주입니다. 결제한 예치금은 매장에 환불되었습니다.';
      case 'CANCELLED':
        return '취소된 발주입니다.';
      default:
        return null;
    }
  })();

  const handleFinalApprove = async () => {
    setDeciding(true);
    try {
      await approveOrder(orderId, detail.quantityKey);
      Toast.success(`발주 #${orderId}을(를) 최종 승인했습니다.`);
      setConfirm(null);
      setTab('delivery');
      loadDetail();
      loadDelivery();
    } catch (err) {
      // 재고 부족으로 자동 반려·환불됐거나 다른 관리자가 먼저 처리했으면 화면을 다시 불러온다
      if (isStaleDataError(err)) { setConfirm(null); loadDetail(); loadDelivery(); }
    } finally { setDeciding(false); }
  };

  const handleFinalReject = async () => {
    const reason = rejectText.trim();
    if (!reason) { Toast.warning('반려 사유를 입력해 주세요. 점주에게 그대로 보입니다.'); return; }
    setDeciding(true);
    try {
      await rejectOrder(orderId, { reason, quantityKey: detail.quantityKey });
      Toast.success(`발주 #${orderId}을(를) 반려하고 예치금을 환불했습니다.`);
      setConfirm(null);
      setRejectText('');
      loadDetail();
    } catch (err) {
      if (isStaleDataError(err)) { setConfirm(null); loadDetail(); }
    } finally { setDeciding(false); }
  };

  const infoRows = [
    { label: '주문번호', value: `#${detail.orderRequestId}` },
    { label: '매장', value: detail.storeName || '소속 없음' },
    { label: '신청자', value: <PersonName name={detail.employeeName} /> },
    { label: '신청일시', value: formatDate(detail.requestDate) },
    detail.deliveryDueDate && { label: '배송 요청 기한', value: <DueDateText date={detail.deliveryDueDate} open={isOrderOpen(detail.status) || (!!delivery && delivery.status !== 'COMPLETED')} /> },
    { label: '품목', value: `${itemCount}개 품목 · ${statusCounts}` },
    ...(detail.rejectReason ? [{ label: '반려 사유', value: <span className="text-rose-700">{detail.rejectReason}</span> }] : []),
  ];

  // 신청 품목 표의 '본사 재고' 칸 — 아직 처리 전 품목이 모자라면 빨갛게
  const stockCell = (item) => {
    const short = isPending(item) && item.hqStock != null && item.hqStock < (item.quantity ?? 0);
    return (
      <td className={`px-6 py-4 text-sm align-top whitespace-nowrap ${short ? 'text-rose-600 font-semibold' : 'text-slate-600'}`}>
        {item.hqStock == null ? '-' : item.hqStock.toLocaleString()}
        {short && <span className="block text-[11px]">부족 {((item.quantity ?? 0) - item.hqStock).toLocaleString()}</span>}
      </td>
    );
  };

  return (
    <OrderDetailLayout backTo="/admin/orders" orderId={detail.orderRequestId} storeName={detail.storeName} amount={detail.totalPrice}
      badge={<OrderStatusBadge status={detail.status} />} notice={notice} noticeDanger={shortItems.length > 0} infoRows={infoRows}
      itemsTitle={`${firstItemName || '-'}${itemCount > 1 ? ` 외 ${itemCount - 1}건` : ''}`}
      summary={[
        { label: '품목 수', value: `${itemCount}개` },
        { label: '품목 상태', value: statusCounts },
        checksStock && { label: '본사 재고', value: shortItems.length > 0 ? `부족 ${shortItems.length}품목` : '모두 충분', cls: shortItems.length > 0 ? 'text-rose-600 font-semibold' : 'text-emerald-700' },
      ]}
      amountLabel={detail.status === 'REJECTED' ? '환불 금액' : '결제 금액'}
      tab={tab} onTabChange={setTab} itemCount={itemCount}
      actions={isAwaitingHq ? (
        <div className="grid grid-cols-2 gap-3">
          <button type="button" onClick={() => { setRejectText(''); setConfirm('reject'); }} disabled={deciding}
            className="h-12 rounded-full border border-rose-300 bg-white text-sm font-semibold text-rose-700 hover:bg-rose-50 disabled:opacity-50">
            발주 반려
          </button>
          <button type="button" onClick={() => setConfirm('approve')} disabled={deciding || heldCount > 0}
            className="h-12 rounded-full bg-indigo-600 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-50">
            최종 승인
          </button>
        </div>
      ) : (
        <p className="rounded-xl bg-slate-50 px-4 py-3 text-xs text-slate-500">
          {checksStock ? '품목별 처리가 시작된 발주입니다. 남은 품목은 아래 신청 품목에서 골라 처리해 주세요.' : '본사 승인 대기 상태가 아니라 이 화면에서 최종 승인·반려할 수 없습니다.'}
        </p>
      )}>
      {tab === 'delivery' && !delivery && (
        <p className="rounded-2xl border border-slate-200 bg-white px-6 py-10 text-center text-sm text-slate-500">
          배송은 본사가 최종 승인한 뒤에 만들어집니다.
        </p>
      )}

      {tab === 'delivery' && delivery && (
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-3">
          <div className="flex items-center justify-between flex-wrap gap-2">
            <div>
              <h3 className="text-sm font-bold text-slate-800">배송 / 운송장</h3>
              <p className="text-xs text-slate-500 mt-0.5">
                상태: {DELIVERY_STATUS_LABEL[delivery.status] || delivery.status}
                {delivery.carrier ? ` · ${delivery.carrier}` : ''}
              </p>
            </div>
            <div className="flex items-center gap-2 flex-wrap">
              {delivery.status === 'READY' && (
                <>
                  <button
                    type="button"
                    onClick={handleGenerateWaybill}
                    disabled={issuing || starting}
                    className="inline-flex items-center gap-1.5 px-3 py-2 text-xs font-semibold rounded-xl bg-amber-50 text-amber-800 border border-amber-200 hover:bg-amber-100 disabled:opacity-50"
                  >
                    {issuing ? <Spinner size="sm" /> : '📦'} 택배사 연동 자동발급
                  </button>
                  {delivery.trackingNumber && (
                    <button
                      type="button"
                      onClick={handleStartShipping}
                      disabled={starting || issuing}
                      className="px-3 py-2 text-xs font-semibold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50"
                    >
                      {starting ? '처리 중…' : '발송 시작'}
                    </button>
                  )}
                </>
              )}
              {delivery.trackingNumber && (
                <button
                  type="button"
                  onClick={() => setTrackOpen(true)}
                  className="inline-flex items-center gap-1 px-3 py-2 text-xs font-semibold rounded-xl bg-sky-50 text-sky-700 border border-sky-200 hover:bg-sky-100"
                >
                  🚚 배송 조회
                </button>
              )}
            </div>
          </div>
          {delivery.trackingNumber ? (
            <p className="font-mono text-sm text-slate-800 bg-slate-50 border border-slate-100 rounded-xl px-3 py-2 w-fit">
              {delivery.trackingNumber}
            </p>
          ) : (
            <p className="text-xs text-slate-400">운송장 번호가 아직 없습니다. 자동발급 또는 배송 관리 화면에서 등록하세요.</p>
          )}
        </div>
      )}

      {tab === 'items' && (
      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
        <div className="px-6 py-4 border-b border-slate-200 flex items-center justify-between flex-wrap gap-3">
          <div>
            <h3 className="text-lg font-bold text-slate-800">신청 품목 내역</h3>
            {canDecide && pendingItems.length > 0 && (
              <p className="mt-0.5 text-sm text-slate-500" aria-live="polite">
                {pickedItems.length > 0
                  ? <><b className="text-slate-900">{pickedItems.length}개</b> 선택 · {formatCurrency(pickedItems.reduce((sum, i) => sum + (i.subTotal || 0), 0))}</>
                  : '품목을 체크하면 한꺼번에 승인 · 반려 · 대기할 수 있습니다.'}
              </p>
            )}
          </div>
          {canDecide && pendingItems.length > 0 && (
            <div className="flex items-center gap-2" role="group" aria-label="선택한 품목 처리">
              {DECISIONS.map((b) => (
                <button key={b.status} type="button" disabled={pickedItems.length === 0} onClick={() => setDecision({ status: b.status, items: pickedItems })}
                  className={`px-4 py-2 text-sm font-semibold rounded-xl border whitespace-nowrap disabled:opacity-40 ${b.cls}`}>
                  선택 {b.label}
                </button>
              ))}
            </div>
          )}
        </div>

        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-slate-100">
            <thead className="bg-slate-50">
              <tr>
                {canDecide && pendingItems.length > 0 && (
                  <th className="pl-6 pr-1 py-3 w-10">
                    <input type="checkbox" aria-label="처리할 품목 모두 선택" checked={allPicked}
                      ref={(el) => { if (el) el.indeterminate = pickedItems.length > 0 && !allPicked; }}
                      onChange={() => setPicked(allPicked ? new Set() : new Set(pendingItems.map((i) => i.orderDetailId)))}
                      className="w-4 h-4 accent-indigo-600 cursor-pointer" />
                  </th>
                )}
                {['상품명', '수량', ...(checksStock ? ['본사 재고'] : []), '단가', '소계', '상태', '처리'].map((h) => (
                  <th key={h} className="px-6 py-3 text-left text-[11px] font-semibold text-slate-500 uppercase tracking-wider whitespace-nowrap">{h}</th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-50 bg-white">
              {detail.items?.map((item) => {
                const open = canDecide && isPending(item);
                return (
                  <tr key={item.orderDetailId} className={`transition-colors ${picked.has(item.orderDetailId) ? 'bg-indigo-50/50' : 'hover:bg-slate-50'}`}>
                    {canDecide && pendingItems.length > 0 && (
                      <td className="pl-6 pr-1 py-4 align-top">
                        {open && <input type="checkbox" aria-label={`${item.itemName} 선택`} checked={picked.has(item.orderDetailId)} onChange={() => togglePick(item.orderDetailId)}
                          className="w-4 h-4 accent-indigo-600 cursor-pointer" />}
                      </td>
                    )}
                    <td className="px-6 py-4 text-sm font-medium text-slate-800 align-top min-w-[160px]">{item.itemName}</td>
                    <td className="px-6 py-4 text-sm text-slate-600 align-top">{(item.quantity ?? 0).toLocaleString()}</td>
                    {checksStock && stockCell(item)}
                    <td className="px-6 py-4 text-sm text-slate-600 align-top whitespace-nowrap">{formatCurrency(item.priceSnapshot)}</td>
                    <td className="px-6 py-4 text-sm font-semibold text-slate-700 align-top whitespace-nowrap">{formatCurrency(item.subTotal)}</td>
                    <td className="px-6 py-4 align-top min-w-[140px]">
                      <DetailStatusBadge status={item.status} />
                      {item.processReason && <p className="mt-1 max-w-[220px] text-xs text-slate-600 break-words">{item.processReason}</p>}
                    </td>
                    <td className="px-6 py-4 align-top">
                      {open ? (
                        <div className="flex items-center gap-1.5">
                          {DECISIONS.map((b) => (
                            <button key={b.status} type="button" onClick={() => setDecision({ status: b.status, items: [item] })}
                              aria-label={`${item.itemName} ${b.label}`}
                              className={`px-2.5 py-1 text-xs font-semibold rounded-lg border whitespace-nowrap transition-colors ${b.cls}`}>
                              {b.label}
                            </button>
                          ))}
                        </div>
                      ) : <span className="text-xs text-slate-400 whitespace-nowrap">{isPending(item) ? '-' : '처리 완료'}</span>}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
      )}

      {decision && (
        <ItemDecisionModal orderId={detail.orderRequestId} storeName={detail.storeName} status={decision.status} items={decision.items} quantityKey={detail.quantityKey}
          onClose={() => setDecision(null)}
          onDone={() => { setDecision(null); loadDetail(); loadDelivery(); }} />
      )}

      {/* 최종 승인 확인 창 — 무엇을 얼마나 승인하는지, 본사 재고가 어떻게 바뀌는지 보여 주고 한 번 더 누르게 한다 */}
      {confirm === 'approve' && (
        <ModalFrame title="최종 승인 확인" size="lg"
          subtitle={<>발주 #{detail.orderRequestId} · {detail.storeName || '소속 없음'} · <PersonName name={detail.employeeName} /></>}
          onClose={() => setConfirm(null)} busy={deciding}
          footer={(
            <ModalButtons onCancel={() => setConfirm(null)} onConfirm={handleFinalApprove} busy={deciding}
              disabled={shortItems.length > 0 || pendingItems.length === 0}
              confirmLabel={`${formatCurrency(pendingTotal)} 최종 승인`} />
          )}>
          <div className="rounded-xl border border-slate-200 overflow-hidden">
            <table className="w-full text-sm">
              <thead className="bg-slate-50 text-xs text-slate-500">
                <tr>
                  <th className="px-4 py-2.5 text-left font-semibold">상품</th>
                  <th className="px-3 py-2.5 text-right font-semibold">수량</th>
                  <th className="px-3 py-2.5 text-right font-semibold">본사 재고 → 승인 뒤</th>
                  <th className="px-4 py-2.5 text-right font-semibold">소계</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {pendingItems.map((i) => {
                  const short = i.hqStock != null && i.hqStock < (i.quantity ?? 0);
                  return (
                    <tr key={i.orderDetailId}>
                      <td className="px-4 py-2.5 text-slate-800">{i.itemName}</td>
                      <td className="px-3 py-2.5 text-right text-slate-700">{(i.quantity ?? 0).toLocaleString()}</td>
                      <td className={`px-3 py-2.5 text-right whitespace-nowrap ${short ? 'text-rose-600 font-semibold' : 'text-slate-600'}`}>
                        {i.hqStock == null ? '-' : `${i.hqStock.toLocaleString()} → ${short ? '부족' : (i.hqStock - (i.quantity ?? 0)).toLocaleString()}`}
                      </td>
                      <td className="px-4 py-2.5 text-right text-slate-700">{formatCurrency(i.subTotal)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <ModalSummary rows={[{ label: `승인 품목 ${pendingItems.length}개`, value: formatCurrency(pendingTotal), strong: true }]} />
          {shortItems.length > 0 ? (
            <ModalNotes tone="danger" notes={[
              `본사 재고가 모자란 품목이 ${shortItems.length}개 있어 최종 승인할 수 없습니다.`,
              '승인하면 이 발주는 자동 반려·환불됩니다. 품목별로 처리하거나 입고 뒤 다시 승인해 주세요.',
            ]} />
          ) : (
            <ModalNotes notes={[
              '승인하면 본사 재고에서 위 수량만큼 빠지고 매장으로 가는 배송이 만들어집니다.',
              '승인 뒤에는 이 화면에서 되돌릴 수 없습니다.',
            ]} />
          )}
        </ModalFrame>
      )}

      {/* 최종 반려 확인 창 — 환불 금액을 보여 주고, 점주에게 보일 반려 사유를 반드시 받는다 */}
      {confirm === 'reject' && (
        <ModalFrame title="발주 반려 확인"
          subtitle={`발주 #${detail.orderRequestId} · ${detail.storeName || '소속 없음'} · ${firstItemName || '-'}${itemCount > 1 ? ` 외 ${itemCount - 1}건` : ''}`}
          onClose={() => setConfirm(null)} busy={deciding}
          footer={(
            <ModalButtons onCancel={() => setConfirm(null)} onConfirm={handleFinalReject} busy={deciding} danger
              disabled={!rejectText.trim()} confirmLabel="최종 반려 · 환불" />
          )}>
          <ModalSummary rows={[{ label: '매장에 환불할 예치금', value: formatCurrency(detail.totalPrice), strong: true, tone: 'danger' }]} />
          <ReasonField label="반려 사유" placeholder="예: 해당 상품 단종으로 공급이 어렵습니다." value={rejectText} onChange={setRejectText} />
          <ModalNotes notes={['반려 사유는 점주와 직원에게 그대로 보입니다.', '반려 뒤에는 되돌릴 수 없습니다.']} />
        </ModalFrame>
      )}

      <DeliveryTrackingModal
        open={trackOpen}
        onClose={() => setTrackOpen(false)}
        carrier={delivery?.carrier}
        trackingNumber={delivery?.trackingNumber}
      />
    </OrderDetailLayout>
  );
}
