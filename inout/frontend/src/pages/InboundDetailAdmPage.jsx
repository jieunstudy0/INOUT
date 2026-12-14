import { Fragment, useCallback, useEffect, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { getInboundDetail } from '../api/inboundApi';
import AuthImage from '../components/common/AuthImage';
import BackButton from '../components/common/BackButton';
import EmptyState from '../components/common/EmptyState';
import InfoTable from '../components/common/InfoTable';
import Spinner from '../components/common/Spinner';
import StepList from '../components/common/StepList';
import TrackingTimeline from '../components/delivery/TrackingTimeline';
import DraftReviewBar from '../components/inbound/DraftReviewBar';
import InboundInspectModal from '../components/inbound/InboundInspectModal';
import SupplierReplyButtons from '../components/inbound/SupplierReplyButtons';
import ProductionCancelButton from '../components/order/ProductionCancelButton';
import ProductionStepButton from '../components/order/ProductionStepButton';
import { DEFAULT_ITEM_IMAGE } from '../utils/images';
import { INBOUND_STAGE } from '../utils/inboundStage';
import { costWon } from '../utils/sales';
import { formatDateTime } from '../utils/stockCount';

const isWaiting = (i) => i.status === 'WAITING' || i.status === 'DELAYED';
const card = 'rounded-2xl border border-slate-200 bg-white p-5';
const primary = 'w-full py-2.5 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50';

function stepsOf(d) {
  const { order, stage } = d;
  const accepted = stage === 'ACCEPTED' || stage === 'COMPLETED';
  const done = stage === 'COMPLETED';
  const sent = stage !== 'DRAFT';
  return [
    { label: d.ai ? 'AI 초안 작성' : '입고 요청 작성', done: true, at: order.requestDate, note: d.ai ? null : d.requesterName },
    d.ai && { label: '본사 승인', done: sent, at: d.approvedAt, note: sent ? null : '품목을 고르면 요청이 나갑니다' },
    ...(order.production ? [
      { label: '공장 수락 · 생산 시작', done: accepted, at: order.productionStartedAt, note: accepted ? order.vendorName : '공장이 만들기 시작하면 눌러 주세요' },
      { label: '공장 출고', done: accepted && order.productionStage === 'SHIPPED', at: order.productionShippedAt, note: order.productionStage === 'SHIPPED' ? null : '출고할 때 로트 번호를 적습니다' },
    ] : [
      { label: '협력사 수락', done: accepted, at: d.supplierRepliedAt || d.shippedAt, note: accepted ? order.vendorName : '협력사 연락을 받으면 눌러 주세요' },
    ]),
    { label: '본사 창고 입고', done, at: d.completedAt, note: done ? d.completedByName : order.inboundStatusLabel?.startsWith('일부 입고') ? order.inboundStatusLabel : '도착하면 입고 검수를 합니다' },
  ].filter(Boolean);
}

function ItemTable({ d, picked, onPick }) {
  const items = d.order.items || [];
  const waiting = items.filter(isWaiting);
  const drafting = d.stage === 'DRAFT' && waiting.length > 0;
  const received = items.some((i) => i.receivedQuantity != null);
  const allPicked = waiting.length > 0 && waiting.every((i) => picked.has(i.orderDetailId));
  const toggle = (id) => { const next = new Set(picked); if (!next.delete(id)) next.add(id); onPick(next); };
  const th = 'px-3 py-3 text-right text-xs font-semibold text-slate-500 whitespace-nowrap';
  const num = 'px-3 py-3 text-right text-sm tabular-nums whitespace-nowrap';
  const cols = 5 + (drafting ? 1 : 0) + (received ? 1 : 0);
  return (
    <div className="rounded-2xl border border-slate-200 bg-white overflow-x-auto">
      <table className="min-w-full">
        <thead className="bg-slate-50">
          <tr>
            {drafting && (
              <th className="pl-4 py-3 w-8">
                <input type="checkbox" aria-label="모두 고르기" checked={allPicked} className="w-4 h-4 accent-indigo-600"
                  onChange={() => onPick(allPicked ? new Set() : new Set(waiting.map((i) => i.orderDetailId)))} />
              </th>
            )}
            <th className="px-4 py-3 text-left text-xs font-semibold text-slate-500">품목</th>
            <th className={th}>본사 재고</th>
            <th className={th}>요청 수량</th>
            {received && <th className={th}>받은 수량</th>}
            <th className={th}>원가</th>
            <th className={th}>금액</th>
          </tr>
        </thead>
        <tbody>
          {items.map((i) => {
            const rejected = i.status === 'REJECTED';
            const short = i.receivedQuantity != null && i.receivedQuantity < i.quantity;
            return (
              <Fragment key={i.orderDetailId}>
                <tr className={`border-t border-slate-100 ${rejected ? 'opacity-50' : picked.has(i.orderDetailId) ? 'bg-indigo-50/50' : ''}`}>
                  {drafting && (
                    <td className="pl-4 py-3">
                      {isWaiting(i) && <input type="checkbox" aria-label={`${i.itemName} 고르기`} checked={picked.has(i.orderDetailId)} onChange={() => toggle(i.orderDetailId)} className="w-4 h-4 accent-indigo-600" />}
                    </td>
                  )}
                  <td className="px-4 py-3">
                    <Link to={`/admin/stock/${i.itemId}`} className="flex items-center gap-3 min-w-[170px] group">
                      <AuthImage src={i.imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt="" loading="lazy" className="shrink-0 w-12 h-12 rounded-[10px] object-cover bg-slate-50 border border-slate-200" />
                      <span className="text-sm font-semibold text-slate-800 group-hover:underline underline-offset-4">
                        {i.itemName}
                        {rejected && <span className="block text-xs font-normal text-slate-500">요청하지 않음</span>}
                        {drafting && i.status === 'APPROVED' && <span className="block text-xs font-normal text-emerald-700">승인함</span>}
                      </span>
                    </Link>
                  </td>
                  <td className={`${num} text-slate-600`}>{i.hqStock == null ? '-' : i.hqStock.toLocaleString()}</td>
                  <td className={`${num} font-semibold text-slate-900`}>{(i.quantity ?? 0).toLocaleString()}</td>
                  {received && (
                    <td className={`${num} ${short ? 'font-semibold text-rose-600' : 'text-slate-700'}`}>
                      {i.receivedQuantity == null ? '-' : i.receivedQuantity.toLocaleString()}
                      {short && <span className="block text-xs">{(i.quantity - i.receivedQuantity).toLocaleString()} 덜 옴</span>}
                    </td>
                  )}
                  <td className={`${num} text-slate-600`}>{costWon(i.priceSnapshot)}</td>
                  <td className={`${num} text-slate-800`}>{i.subTotal == null ? '-' : costWon(i.subTotal)}</td>
                </tr>
                {(i.aiReason || i.lineNote || i.lotNo) && !rejected && (
                  <tr>
                    <td colSpan={cols} className="px-4 pb-3 text-xs text-slate-600 space-y-1">
                      {i.aiReason && <p className="rounded-lg bg-teal-50 text-teal-900 px-3 py-2"><b className="mr-1.5">AI 제안 이유</b>{i.aiReason}</p>}
                      {i.lineNote && <p className="rounded-lg bg-amber-50 text-amber-900 px-3 py-2"><b className="mr-1.5">요청 사항</b>{i.lineNote}</p>}
                      {i.lotNo && <p>로트 {i.lotNo}{i.expiryDate ? ` · 유통기한 ${i.expiryDate}` : ''}</p>}
                    </td>
                  </tr>
                )}
              </Fragment>
            );
          })}
        </tbody>
        <tfoot>
          <tr className="border-t border-slate-200 bg-slate-50">
            <td className="px-4 py-3 text-sm font-semibold text-slate-800" colSpan={cols - 1}>{d.order.production ? '생산 원가 (대금 없음)' : '합계'}{d.order.totalPrice != null && d.order.unknownCostCount > 0 && <span className="font-normal text-slate-500"> · 원가 없는 품목 {d.order.unknownCostCount}개 뺌</span>}</td>
            <td className="px-3 py-3 text-right text-sm font-bold text-slate-900 tabular-nums whitespace-nowrap">{costWon(d.order.totalPrice)}</td>
          </tr>
        </tfoot>
      </table>
    </div>
  );
}

/**
 * 본사 [입고 › 입고 요청 상세] (/admin/inbound/:id). 발주 상세와 따로다.
 * 왼쪽: 무엇을 어디에 요청했는지. 오른쪽: 지금 단계와 다음에 할 일 (초안 승인 → 수락·생산 → 입고 검수).
 */
export default function InboundDetailAdmPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const location = useLocation();
  const [d, setD] = useState(null);
  const [failed, setFailed] = useState(false);
  const [picked, setPicked] = useState(() => new Set());
  // [공장] 화면의 [입고 검수]로 들어오면 창을 바로 연다
  const [inspecting, setInspecting] = useState(!!location.state?.openInbound);

  const load = useCallback(() => getInboundDetail(id)
    .then((data) => { setD(data); setFailed(false); setPicked(new Set()); })
    .catch(() => setFailed(true)), [id]);
  useEffect(() => { load(); }, [load]);

  if (failed || !d) {
    return (
      <div className="max-w-6xl mx-auto space-y-4">
        <BackButton to="/admin/inbound" history />
        {failed ? <div className={card}><EmptyState message="입고 요청을 찾을 수 없습니다." /></div> : <div className="py-20 flex justify-center"><Spinner size="lg" /></div>}
      </div>
    );
  }

  const { order, stage } = d;
  const items = order.items || [];
  const live = items.filter((i) => i.status !== 'REJECTED');
  const waiting = items.filter(isWaiting);
  const canInspect = stage === 'ACCEPTED' && !!d.trackingNumber;
  const closeInspect = () => {
    setInspecting(false);
    if (location.state?.openInbound) navigate(location.pathname, { replace: true, state: null });   // 새로고침해도 다시 열리지 않게
  };

  return (
    <div className="max-w-6xl mx-auto space-y-6">
      <div className="space-y-3">
        <BackButton to="/admin/inbound" history />
        <div className="flex items-center gap-3 flex-wrap">
          <h2 className="text-2xl font-bold text-slate-900">입고 요청 #{d.id}</h2>
          <span className={`px-2.5 py-0.5 rounded-full text-xs font-semibold border ${INBOUND_STAGE[stage].cls}`}>{order.inboundStatusLabel}</span>
        </div>
        <p className="text-sm text-slate-600">
          <b className="text-slate-900">{(live[0] || items[0])?.itemName || '품목 없음'}{live.length > 1 ? ` 외 ${live.length - 1}개 품목` : ''}</b>
          <span className="mx-2 text-slate-300">|</span>{order.vendorName} → 본사 중앙창고
        </p>
        {stage === 'CLOSED' && (
          <p className="rounded-xl bg-slate-100 px-5 py-4 text-sm text-slate-700">이 요청은 닫혔습니다.{order.rejectReason ? ` ${order.rejectReason}` : ' 모든 품목을 요청하지 않기로 했습니다.'}</p>
        )}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_340px] gap-8 items-start">
        <div className="min-w-0 space-y-8">
          <section>
            <h3 className="text-lg font-bold text-slate-900 mb-3">요청 내용</h3>
            <InfoTable rows={[
              ['공장 · 협력사', <>{order.vendorName}<span className="ml-2 text-xs text-slate-500">{order.production ? '자체 공장 · 생산 요청' : `협력사${d.supplierPhone ? ` · ${d.supplierPhone}` : ''}`}</span></>],
              ['작성', d.ai ? 'AI 초안' : `${d.requesterName} (직접 작성)`],
              ['요청한 때', formatDateTime(order.requestDate)],
              order.inboundPurposeLabel && ['입고 구분', order.inboundPurposeLabel],
              stage !== 'DRAFT' && stage !== 'CLOSED' && [order.desiredInboundDate ? '희망 입고일' : '입고 예정일', order.desiredInboundDate || new Date(order.expectedInboundAt).toLocaleDateString('ko-KR')],
              ['나눠 받기', order.allowPartialInbound === false ? '안 함 (덜 오면 받은 만큼만 입고하고 닫음)' : '허용'],
              d.memo && ['메모', d.memo],
            ]} />
          </section>
          <section>
            <h3 className="text-lg font-bold text-slate-900 mb-3">입고할 품목</h3>
            <ItemTable d={d} picked={picked} onPick={setPicked} />
          </section>
        </div>

        <aside className="lg:sticky lg:top-24 space-y-5">
          <section className={card}>
            <h3 className="text-base font-bold text-slate-900 mb-4">진행 상태</h3>
            <StepList steps={stepsOf(d)} closed={stage === 'CLOSED'} />
            {stage !== 'COMPLETED' && stage !== 'CLOSED' && (
              <div className="mt-5 pt-5 border-t border-slate-100 space-y-2">
                {stage === 'DRAFT' && <DraftReviewBar id={d.id} supplierName={order.vendorName} production={order.production} waiting={waiting} picked={picked} onChanged={load} />}
                {stage === 'REQUESTED' && !order.production && <SupplierReplyButtons id={d.id} supplierName={order.vendorName} onChanged={load} />}
                {stage !== 'DRAFT' && order.production && (
                  <>
                    <ProductionStepButton orderId={d.id} factoryName={order.vendorName} stage={order.productionStage}
                      lines={items.filter((i) => i.status === 'APPROVED')} onChanged={load} className={primary} />
                    <ProductionCancelButton orderId={d.id} factoryName={order.vendorName} stage={order.productionStage} onChanged={load}
                      className="w-full py-2.5 text-sm font-semibold rounded-lg border border-slate-300 text-slate-600 hover:text-rose-600 hover:border-rose-300" />
                  </>
                )}
                {canInspect && <button type="button" onClick={() => setInspecting(true)} className={primary}>입고 검수</button>}
              </div>
            )}
          </section>
          {d.trackingNumber && (
            <section className={card}>
              <h3 className="text-base font-bold text-slate-900">{stage === 'COMPLETED' ? '들어온 배송' : '오는 중인 배송'}</h3>
              <p className="mt-1 mb-4 text-sm text-slate-600">{d.carrier || 'CJ대한통운'} · <span className="font-mono text-slate-900">{d.trackingNumber}</span></p>
              <TrackingTimeline carrier={d.carrier} trackingNumber={d.trackingNumber} refreshKey={`${stage}|${d.completedAt || ''}`} />
            </section>
          )}
        </aside>
      </div>

      {inspecting && canInspect && <InboundInspectModal id={d.id} order={order} onClose={closeInspect} onChanged={load} />}
    </div>
  );
}
