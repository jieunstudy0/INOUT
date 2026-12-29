import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import AuthImage from '../common/AuthImage';
import BackButton from '../common/BackButton';
import EmptyState from '../common/EmptyState';
import InfoTable from '../common/InfoTable';
import PersonName from '../common/PersonName';
import Spinner from '../common/Spinner';
import StepList from '../common/StepList';
import DueDateText from '../order/DueDateText';
import DeliveryStatusBadge from './DeliveryStatusBadge';
import ExpectedDateText from './ExpectedDateText';
import TrackingTimeline from './TrackingTimeline';
import { DEFAULT_ITEM_IMAGE } from '../../utils/images';
import { formatDateTime } from '../../utils/stockCount';

const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;
const h3 = 'text-lg font-bold text-slate-900 mb-3';
const card = 'rounded-2xl border border-slate-200 bg-white';

/** 단계 안내: 본사는 다음에 할 일, 매장은 무엇을 기다리는지 */
const STEP_NOTE = {
  hq: { waybill: '운송장 번호를 넣거나 자동발급하세요', ship: '발송하면 매장에 알림이 갑니다', receive: '매장이 받은 수량을 확인하면 끝납니다' },
  store: { waybill: '본사가 운송장을 준비하고 있습니다', ship: '본사에서 발송하면 알림이 옵니다', receive: '받은 수량을 확인하면 끝납니다' },
};

/** 진행 단계: INOUT에 남은 기록으로 만든다. at이 있으면 끝난 단계, 처음으로 비어 있는 단계가 지금 단계다 */
function stepsOf(d, note) {
  const shipped = d.status !== 'READY';
  const arrived = d.status === 'COMPLETED';
  return [
    { label: '본사 승인', done: true, at: d.approvedAt || d.createdAt },
    { label: '운송장 등록', done: shipped || !!d.trackingNumber, note: d.trackingNumber ? null : note.waybill },
    { label: '발송', done: shipped, at: d.shippedAt, note: shipped ? null : note.ship },
    { label: '배송 완료', done: arrived, at: d.deliveredAt, note: shipped && !arrived && d.expectedDate ? <ExpectedDateText date={d.expectedDate} /> : null },
    { label: '매장 수령 확인', done: !!d.receivedAt, at: d.receivedAt, note: d.receivedByName || (arrived ? note.receive : null) },
    ...(d.resendShippedAt ? [{ label: '부족분 보충 수령', done: false, note: `${formatDateTime(d.resendShippedAt)}에 보충 발송했습니다` }] : []),
  ];
}

/** 상품 사진과 이름. 이 사람이 볼 수 있는 상품 화면이 있으면(href) 그리로 간다 */
function ItemCell({ line, href }) {
  const body = (
    <>
      <AuthImage src={line.imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt="" loading="lazy"
        className="shrink-0 w-12 h-12 rounded-[10px] object-cover bg-slate-50 border border-slate-200" />
      <span className={`text-sm font-semibold text-slate-800 ${href ? 'group-hover:underline underline-offset-4' : ''}`}>{line.itemName}</span>
    </>
  );
  const cls = 'flex items-center gap-3 min-w-[180px] group';
  return href ? <Link to={href} className={cls}>{body}</Link> : <div className={cls}>{body}</div>;
}

function ItemTable({ d, itemHref }) {
  const showReceived = !!d.receivedAt;
  const th = 'px-3 py-3 text-right text-xs font-semibold text-slate-500 whitespace-nowrap';
  return (
    <div className={`${card} overflow-x-auto`}>
      <table className="min-w-full">
        <thead className="bg-slate-50">
          <tr>
            <th className="px-4 py-3 text-left text-xs font-semibold text-slate-500">품목</th>
            <th className={th}>보내는 수량</th>
            {showReceived && <th className={th}>받은 수량</th>}
            <th className={th}>단가</th>
            <th className={th}>금액</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {d.lines.map((l) => {
            const shortQty = l.receivedQty == null ? 0 : l.orderedQty - l.receivedQty - l.refundedQty;   // 환불한 것은 부족이 아니다
            const short = shortQty > 0;
            return (
              <tr key={l.orderDetailId}>
                <td className="px-4 py-3">
                  <ItemCell line={l} href={itemHref?.(l)} />
                </td>
                <td className="px-3 py-3 text-right text-sm font-semibold text-slate-900 tabular-nums whitespace-nowrap">
                  {l.orderedQty.toLocaleString()}{l.unitDescription ? ` ${l.unitDescription}` : '개'}
                </td>
                {showReceived && (
                  <td className={`px-3 py-3 text-right text-sm tabular-nums whitespace-nowrap ${short ? 'font-semibold text-rose-600' : 'text-slate-700'}`}>
                    {l.receivedQty == null ? <span className="text-xs text-slate-400">기록 없음</span> : l.receivedQty.toLocaleString()}
                    {short && <span className="block text-xs">{shortQty.toLocaleString()} 부족</span>}
                    {l.refundedQty > 0 && <span className="block text-xs text-slate-500">{l.refundedQty} 환불</span>}
                    {l.resendPendingQty > 0 && <span className="block text-xs text-sky-700">{l.resendPendingQty} 보충 중</span>}
                  </td>
                )}
                <td className="px-3 py-3 text-right text-sm text-slate-600 tabular-nums whitespace-nowrap">{won(l.unitPrice)}</td>
                <td className="px-3 py-3 text-right text-sm text-slate-800 tabular-nums whitespace-nowrap">{won(l.unitPrice * l.orderedQty)}</td>
              </tr>
            );
          })}
        </tbody>
        <tfoot>
          <tr className="border-t border-slate-200 bg-slate-50">
            <td className="px-4 py-3 text-sm font-semibold text-slate-800" colSpan={showReceived ? 4 : 3}>
              {d.lines.length}개 품목 합계
            </td>
            <td className="px-3 py-3 text-right text-sm font-bold text-slate-900 tabular-nums whitespace-nowrap">{won(d.linesTotal)}</td>
          </tr>
        </tfoot>
      </table>
    </div>
  );
}

/**
 * 배송 상세의 공통 모양 (본사 배송 관리, 점주·직원 배송 조회).
 * 왼쪽: 어떤 발주에서 시작된 배송인지와 보내는 품목. 오른쪽: 지금 어디까지 진행됐는지.
 * 이 안에는 처리 버튼이 없다. 할 수 있는 일은 부르는 화면이 actions로 넣는다 → 점주·직원은 조회만.
 *
 * fetchDetail: () => Promise<상세>  (useCallback으로 감싼다)
 * viewer: 'hq' | 'store' — 단계 안내 문구
 * orderLink: (d) => 노드, itemHref: (line) => 주소, actions: (d, reload) => 노드 (없으면 안 보임)
 */
export default function DeliveryDetailView({ fetchDetail, backTo, viewer, orderLink, itemHref, actions }) {
  const [d, setD] = useState(null);
  const [failed, setFailed] = useState(false);

  const load = useCallback(() => fetchDetail()
    .then((data) => { setD(data); setFailed(false); })
    .catch(() => setFailed(true)), [fetchDetail]);
  useEffect(() => { load(); }, [load]);

  if (failed || !d) {
    return (
      <div className="max-w-6xl mx-auto space-y-4">
        <BackButton to={backTo} history />
        {failed ? <div className={card}><EmptyState message="배송 정보를 찾을 수 없습니다." /></div>
          : <div className="py-20 flex justify-center"><Spinner size="lg" /></div>}
      </div>
    );
  }

  return (
    <div className="max-w-6xl mx-auto space-y-6">
      <div className="space-y-3">
        <BackButton to={backTo} history />
        <div className="flex items-center gap-3 flex-wrap">
          <h2 className="text-2xl font-bold text-slate-900">배송 상세</h2>
          <DeliveryStatusBadge status={d.status} />
        </div>
        <p className="text-sm text-slate-600">
          <b className="text-slate-900">{d.lines[0]?.itemName || '품목 없음'}{d.lines.length > 1 ? ` 외 ${d.lines.length - 1}개 품목` : ''}</b>
          <span className="mx-2 text-slate-300">|</span>본사 중앙창고 → {d.toName}
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_340px] gap-8 items-start">
        <div className="min-w-0 space-y-8">
          <section>
            <div className="flex items-center justify-between gap-3 mb-3">
              <h3 className="text-lg font-bold text-slate-900">이 배송이 시작된 발주</h3>
              {orderLink?.(d)}
            </div>
            <InfoTable rows={[
              ['발주번호', <b>#{d.orderId}</b>],
              ['발주한 매장', <>{d.toName} · <PersonName name={d.requestUserName} /></>],
              ['발주한 때', formatDateTime(d.requestDate)],
              d.deliveryDueDate && ['배송 요청 기한', <DueDateText date={d.deliveryDueDate} open={d.status !== 'COMPLETED'} />],
              d.paidByName && ['결제한 점주', <PersonName name={d.paidByName} />],
              ['본사 승인', d.approvedAt ? formatDateTime(d.approvedAt) : '기록 없음'],
              d.memo && ['메모', d.memo],
            ]} />
          </section>

          <section>
            <h3 className={h3}>배송 품목</h3>
            <ItemTable d={d} itemHref={itemHref} />
            {d.excluded.length > 0 && (
              <div className="mt-3 rounded-xl bg-slate-50 px-4 py-3 text-sm text-slate-600">
                <p className="font-semibold text-slate-700">같은 발주에 있지만 보내지 않는 품목</p>
                <ul className="mt-1 space-y-0.5">
                  {d.excluded.map((e, i) => <li key={`${e.itemName}-${i}`}>{e.itemName} {e.quantity.toLocaleString()}개 · {e.statusLabel}{e.reason ? ` (${e.reason})` : ''}</li>)}
                </ul>
              </div>
            )}
          </section>

          <section>
            <h3 className={h3}>받는 곳</h3>
            <InfoTable rows={[
              ['매장', d.toName],
              ['받는 사람', `${d.receiverName} · ${d.receiverPhone}`],
              ['주소', d.destinationAddress],
            ]} />
          </section>
        </div>

        {/* 매장은 휴대폰으로 보는 일이 많아, 좁은 화면에서는 상태와 수령 확인 버튼이 먼저 나온다 */}
        <aside className={`lg:sticky lg:top-24 space-y-5 ${viewer === 'store' ? 'order-first lg:order-none' : ''}`}>
          <section className={`${card} p-5`}>
            <h3 className="text-base font-bold text-slate-900 mb-4">배송 상태</h3>
            <StepList steps={stepsOf(d, STEP_NOTE[viewer])} />
            {d.issueCount > 0 && viewer === 'store' && (
              <p className="mt-4 text-sm text-slate-600">본사에 보낸 이상 신고 {d.issueCount}건{d.openIssueCount > 0 ? ` · 처리 중 ${d.openIssueCount}건` : ' · 모두 처리됨'}</p>
            )}
            {actions && <div className="mt-5 pt-5 border-t border-slate-100 space-y-2 empty:hidden">{actions(d, load)}</div>}
          </section>

          <section className={`${card} p-5`}>
            <h3 className="text-base font-bold text-slate-900">택배 조회</h3>
            {d.trackingNumber ? (
              <>
                <p className="mt-1 mb-4 text-sm text-slate-600">{d.carrier || 'CJ대한통운'} · <span className="font-mono text-slate-900">{d.trackingNumber}</span></p>
                <TrackingTimeline carrier={d.carrier} trackingNumber={d.trackingNumber} refreshKey={`${d.status}|${d.deliveredAt || ''}`} />
              </>
            ) : <p className="mt-2 text-sm text-slate-500">{viewer === 'hq' ? '운송장을 등록하면' : '본사가 운송장을 등록하면'} 이동 내역이 나옵니다.</p>}
          </section>
        </aside>
      </div>
    </div>
  );
}
