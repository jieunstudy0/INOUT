import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { cancelChangeRequest, changeRequestStatus, getChangeRequest } from '../api/changeRequestApi';
import AuthImage from '../components/common/AuthImage';
import AutoGrowTextarea from '../components/common/AutoGrowTextarea';
import BackButton from '../components/common/BackButton';
import EmptyState from '../components/common/EmptyState';
import InfoTable from '../components/common/InfoTable';
import PersonName from '../components/common/PersonName';
import Spinner from '../components/common/Spinner';
import StepList from '../components/common/StepList';
import DeliveryStatusBadge from '../components/delivery/DeliveryStatusBadge';
import IssueSettlePanel from '../components/request/IssueSettlePanel';
import OwnerTaskPanel from '../components/request/OwnerTaskPanel';
import { ReturnSendPanel } from '../components/request/ReturnPanels';
import RequestStatusPill from '../components/request/RequestStatusPill';
import { hasOwnerTask } from '../utils/changeRequest';
import { confirmDialog } from '../utils/dialog';
import { DEFAULT_ITEM_IMAGE } from '../utils/images';
import { isStaleDataError } from '../utils/resultCodes';
import { formatDateTime } from '../utils/stockCount';
import { Toast } from '../utils/toast';

const h3 = 'text-lg font-bold text-slate-900 mb-3';
const card = 'rounded-2xl border border-slate-200 bg-white';
const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;

const CLOSED = { REJECTED: '반려', CANCELLED: '요청 취소' };

/** 처리 단계. 발주의 수량 부족·파손·오배송은 재고 처리까지, 그 밖은 접수 → 처리 → 완료 */
function stepsOf({ request: r, order, stockIssue, confirmed, wrong }) {
  const received = { label: '요청 접수', done: true, at: r.createdAt, note: r.requesterName };
  if (CLOSED[r.status]) return [received, { label: CLOSED[r.status], done: true, at: r.handledAt, note: r.handledByName }];
  const done = r.status === 'DONE';
  const last = { label: '완료', done, at: r.handledAt };
  if (!stockIssue || (done && !confirmed)) {
    return [received, { label: '처리', done: done || r.status === 'IN_PROGRESS', note: r.handledByName }, last];
  }
  const lines = (order?.lines || []).filter((l) => l.confirmedQty > 0);
  const pending = lines.some((l) => l.resendPendingQty > 0);
  const open = lines.some((l) => l.remainingShortQty > 0);
  const came = (wrong?.items || []).filter((w) => w.confirmedQty > 0);
  const returned = confirmed && came.every((w) => w.restockedQty != null);
  return [
    received,
    { label: '매장 수령 확인', done: Boolean(order?.receivedAt), at: order?.receivedAt, note: order?.receivedAt ? order.receivedByName : '받은 수량이 정해지면 처리할 수 있습니다' },
    { label: '본사 수량 확인', done: confirmed, note: confirmed ? '재고에 반영했습니다' : wrong ? '잘못 간 상품과 못 받은 수량을 정합니다' : '덜 갔거나 파손된 수량을 정합니다' },
    wrong && (!confirmed || came.length > 0) && {
      label: '잘못 온 상품 돌려받기', done: returned,
      note: returned || !confirmed ? null : wrong.sentAt ? `매장이 ${formatDateTime(wrong.sentAt)}에 보냈습니다` : '매장이 본사로 보내기를 기다립니다',
    },
    (!confirmed || lines.length > 0) && { label: '다시 보내기 · 환불', done: done || (confirmed && !open && !pending), note: pending ? '다시 보낸 물건을 매장이 받기를 기다립니다' : done || (confirmed && !open) ? null : '다시 보내거나 예치금으로 환불합니다' },
    last,
  ].filter(Boolean);
}

/** 발주에서 보낸 품목과 지금까지의 수량. 신고한 품목을 위에 둔다 */
function LineTable({ lines, showStock, stockIssue }) {
  const th = 'px-2.5 py-3 text-right text-xs font-semibold text-slate-500 whitespace-nowrap';
  const td = 'px-2.5 py-3 text-right text-sm text-slate-700 tabular-nums whitespace-nowrap align-top';
  const sorted = [...lines].sort((a, b) => Number(b.reportedQty != null) - Number(a.reportedQty != null));
  return (
    <div className={`${card} overflow-x-auto`}>
      <table className="min-w-full">
        <thead className="bg-slate-50">
          <tr>
            <th className="px-4 py-3 text-left text-xs font-semibold text-slate-500">품목</th>
            {stockIssue && <><th className={th}>신고</th><th className={th}>본사 확인</th></>}
            <th className={th}>발주</th>
            <th className={th}>받음</th>
            <th className={th}>남은 부족</th>
            {showStock && <th className={th}>지금 재고</th>}
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {sorted.map((l) => {
            const notes = [
              l.damagedQty > 0 && `파손 ${l.damagedQty}`, l.refundedQty > 0 && `환불 ${l.refundedQty}`, l.resendPendingQty > 0 && `보내는 중 ${l.resendPendingQty}`,
            ].filter(Boolean);
            return (
              <tr key={l.orderDetailId}>
                <td className="px-4 py-3">
                  <div className="flex items-center gap-3 min-w-[170px]">
                    <AuthImage src={l.imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt="" loading="lazy"
                      className="shrink-0 w-12 h-12 rounded-[10px] object-cover bg-slate-50 border border-slate-200" />
                    <span>
                      <span className="block text-sm font-semibold text-slate-800">{l.itemName}</span>
                      <span className="block text-xs text-slate-500">{won(l.unitPrice)}{l.unitDescription ? ` / ${l.unitDescription}` : ''}</span>
                    </span>
                  </div>
                </td>
                {stockIssue && (
                  <>
                    <td className={`${td} ${l.reportedQty > 0 ? 'font-semibold text-rose-600' : ''}`}>{l.reportedQty > 0 ? l.reportedQty : '-'}</td>
                    <td className={td}>
                      {l.confirmedQty == null ? '-' : <b className="text-slate-900">{l.confirmedQty}</b>}
                      {l.storeStockLabel && <span className="block text-xs text-slate-500 whitespace-nowrap">{l.storeStockLabel}</span>}
                      {l.backToHq && <span className="block text-xs text-slate-500 whitespace-nowrap">본사 재고로 되돌림</span>}
                    </td>
                  </>
                )}
                <td className={td}>{l.orderedQty}</td>
                <td className={td}>{l.receivedQty ?? <span className="text-xs text-slate-400">기록 없음</span>}</td>
                <td className={td}>
                  <span className={l.remainingShortQty > 0 ? 'font-semibold text-rose-600' : ''}>{l.remainingShortQty}</span>
                  {notes.map((n) => <span key={n} className="block text-xs text-slate-500">{n}</span>)}
                </td>
                {showStock && <td className={td}>매장 {l.storeStock ?? '-'}<span className="block">본사 {l.hqStock}</span></td>}
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

/** 오배송: 잘못 온 상품과 돌려받은 수량 */
function WrongTable({ items, showStock }) {
  const th = 'px-2.5 py-3 text-right text-xs font-semibold text-slate-500 whitespace-nowrap';
  const td = 'px-2.5 py-3 text-right text-sm text-slate-700 tabular-nums whitespace-nowrap';
  return (
    <div className={`${card} overflow-x-auto`}>
      <table className="min-w-full">
        <thead className="bg-slate-50">
          <tr>
            <th className="px-4 py-3 text-left text-xs font-semibold text-slate-500">상품</th>
            <th className={th}>신고</th><th className={th}>본사 확인</th><th className={th}>재고로 돌아옴</th>
            {showStock && <th className={th}>본사 재고</th>}
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {items.map((w) => (
            <tr key={w.itemId}>
              <td className="px-4 py-3">
                <div className="flex items-center gap-3 min-w-[170px]">
                  <AuthImage src={w.imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt="" loading="lazy"
                    className="shrink-0 w-12 h-12 rounded-[10px] object-cover bg-slate-50 border border-slate-200" />
                  <span className="text-sm font-semibold text-slate-800">{w.itemName}</span>
                </div>
              </td>
              <td className={`${td} font-semibold text-rose-600`}>{w.reportedQty || '-'}</td>
              <td className={td}>{w.confirmedQty ?? '-'}</td>
              <td className={td}>{w.restockedQty ?? '-'}</td>
              {showStock && <td className={td}>{w.hqStock}</td>}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** 답변을 남기고 상태를 바꾸는 칸. 재고로 처리하는 신고는 저절로 완료되므로, 본사가 확인하기 전에 반려할 때만 쓴다 */
function ReplyPanel({ detail, onDone }) {
  const { request: r, stockIssue } = detail;
  const hasTask = hasOwnerTask(r);   // 위에 바로 고치는 칸이 있는 요청
  const [reply, setReply] = useState('');
  const [busy, setBusy] = useState(false);

  const act = async (status) => {
    const message = reply.trim() || null;
    if (status === 'REJECTED' && !message) { Toast.warning('반려 사유를 답변 칸에 입력해 주세요.'); return; }
    setBusy(true);
    try {
      await changeRequestStatus(r.requestId, status, message);
      Toast.success('요청 상태를 바꿨습니다.');
      setReply('');
      onDone();
    } catch (err) {
      if (isStaleDataError(err)) onDone();
    } finally {
      setBusy(false);
    }
  };

  const btn = 'py-2.5 text-sm font-semibold rounded-lg border disabled:opacity-50';
  return (
    <section className={`${card} p-5 space-y-3`}>
      <h3 className="text-base font-bold text-slate-900">{stockIssue ? '답변 · 반려' : hasTask ? '고치지 않고 끝내기' : '답변과 처리'}</h3>
      {hasTask && <p className="text-sm text-slate-600 break-keep">이미 고쳤거나 고칠 것이 없으면 답변을 적고 완료로, 들어줄 수 없으면 사유를 적어 반려로 끝냅니다.</p>}
      {stockIssue && <p className="text-sm text-slate-600 break-keep">문제가 없는 신고면 사유를 적어 반려합니다. 문제가 있으면 위에서 수량을 확인해 처리하고, 모두 처리하면 저절로 완료됩니다.</p>}
      <AutoGrowTextarea minRows={3} maxLength={255} value={reply} onChange={(e) => setReply(e.target.value)} aria-label="답변"
        placeholder="답변 (요청한 사람에게 보입니다. 반려할 때는 사유 필수)"
        className="w-full px-3 py-2 text-sm border border-slate-300 rounded-lg focus:outline-none focus:border-indigo-600" />
      <div className="flex gap-2 [&>button]:flex-1">
        {r.status === 'REQUESTED' && (
          <button type="button" disabled={busy} onClick={() => act('IN_PROGRESS')} className={`${btn} border-slate-300 text-slate-700 hover:bg-slate-50`}>처리 시작</button>
        )}
        {!stockIssue && <button type="button" disabled={busy} onClick={() => act('DONE')} className={`${btn} ${hasTask ? 'border-slate-300 text-slate-700 hover:bg-slate-50' : 'border-indigo-600 bg-indigo-600 text-white hover:bg-indigo-700'}`}>완료</button>}
        <button type="button" disabled={busy} onClick={() => act('REJECTED')} className={`${btn} border-rose-300 text-rose-700 hover:bg-rose-50`}>반려</button>
      </div>
    </section>
  );
}

/** 보낸 사람이 요청을 거둬들이는 칸. 받는 쪽이 처리를 시작하기 전('접수')에만 보인다 */
function CancelPanel({ detail, onDone }) {
  const { request: r, stockIssue } = detail;
  const [busy, setBusy] = useState(false);
  const receiver = r.handler === 'HQ' ? '본사' : '점주';

  const cancel = async () => {
    const ok = await confirmDialog('이 요청을 취소할까요?', {
      title: '요청 취소',
      details: [{ label: '요청', value: r.title }, { label: '보낸 때', value: formatDateTime(r.createdAt) }],
      notes: [
        `취소하면 ${r.handler === 'HQ' ? '본사에' : '점주에게'} 취소 알림이 갑니다.`,
        stockIssue ? '취소한 신고의 수량은 본사가 다시 보내거나 환불하지 않습니다. 잘못 적었다면 취소한 뒤 [새 요청]으로 다시 신고해 주세요.'
          : '취소한 요청은 되돌릴 수 없고, 필요하면 새로 요청해야 합니다.',
      ],
      confirmLabel: '요청 취소',
      cancelLabel: '닫기',
      danger: true,
    });
    if (!ok) return;
    setBusy(true);
    try {
      await cancelChangeRequest(r.requestId);
      Toast.success('요청을 취소했습니다.');
      onDone();
    } catch {
      onDone();   // 그사이 처리가 시작됐으면 지금 상태를 다시 보여 준다 (문구는 인터셉터가 보여 준다)
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className={`${card} p-5 space-y-3`}>
      <p className="text-sm text-slate-600 break-keep">{receiver}가 처리를 시작하기 전까지 취소할 수 있습니다.</p>
      <button type="button" disabled={busy} onClick={cancel}
        className="w-full py-2.5 text-sm font-semibold rounded-lg border border-rose-300 text-rose-700 hover:bg-rose-50 disabled:opacity-50">
        {busy ? '취소하는 중...' : '요청 취소'}
      </button>
    </section>
  );
}

/**
 * 수정 요청 상세 (/admin|owner|emp/requests/:id) — 배송 상세와 같은 모양.
 * 왼쪽: 요청 내용과 가리키는 발주. 오른쪽: 처리 단계와, 처리할 수 있는 사람에게만 처리 칸.
 */
export default function ChangeRequestDetailPage({ role }) {
  const { id } = useParams();
  const navigate = useNavigate();
  const [d, setD] = useState(null);
  const [failed, setFailed] = useState(false);
  const base = `/${role}`;
  const isAdmin = role === 'admin';

  const load = useCallback(() => getChangeRequest(id)
    .then((data) => { setD(data); setFailed(false); })
    .catch(() => setFailed(true)), [id]);
  useEffect(() => { load(); }, [load]);

  if (failed || !d) {
    return (
      <div className="max-w-6xl mx-auto space-y-4">
        <BackButton to={`${base}/requests`} history />
        {failed ? <div className={card}><EmptyState message="요청을 찾을 수 없습니다." /></div>
          : <div className="py-20 flex justify-center"><Spinner size="lg" /></div>}
      </div>
    );
  }

  const { request: r, order, stockIssue } = d;
  const linkBtn = 'shrink-0 px-4 py-2 text-sm font-semibold rounded-full border border-indigo-600 text-indigo-700 hover:bg-indigo-50';
  // 처리할 때마다 새 수량으로 칸을 다시 채운다
  const panelKey = `${r.status}|${d.confirmed}|${d.logs.length}`;

  return (
    <div className="max-w-6xl mx-auto space-y-6">
      <div className="space-y-3">
        <BackButton to={`${base}/requests`} history />
        <div className="flex items-center gap-3 flex-wrap">
          <h2 className="text-2xl font-bold text-slate-900">{isAdmin ? '매장 수정 요청 상세' : '수정 요청 상세'}</h2>
          <RequestStatusPill status={r.status} />
        </div>
        <p className="text-sm text-slate-600">
          <b className="text-slate-900">{r.title}</b>
          <span className="mx-2 text-slate-300">|</span>{r.storeName} → {r.handler === 'HQ' ? '본사' : '점주'}
        </p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_340px] gap-8 items-start">
        <div className="min-w-0 space-y-8">
          <section>
            <h3 className={h3}>요청 내용</h3>
            <InfoTable rows={[
              ['종류', r.issueTypeLabel ? <>{r.categoryLabel} · <b>{r.issueTypeLabel}</b></> : r.categoryLabel],
              ['보낸 사람', <>{r.storeName} · <PersonName name={r.requesterName} /></>],
              ['보낸 때', formatDateTime(r.createdAt)],
              r.refLabel && !order && ['대상', r.refLabel],
              r.amount != null && ['요청 금액', <b>{won(r.amount)}</b>],
              ['내용', <span className="whitespace-pre-wrap">{r.content}</span>],
              r.photoUrl && ['사진', <AuthImage src={r.photoUrl} alt="첨부 사진" className="max-h-80 rounded-[10px] border border-slate-200" />],
              r.responseMessage && ['답변', <><span className="whitespace-pre-wrap">{r.responseMessage}</span> <span className="text-slate-500">— <PersonName name={r.handledByName} /></span></>],
            ]} />
          </section>

          {order && (
            <section>
              <div className="flex items-center justify-between gap-3 mb-3">
                <h3 className="text-lg font-bold text-slate-900">이 요청의 발주</h3>
                {order.deliveryStatus && <Link to={isAdmin ? `/admin/delivery/${order.orderId}` : `${base}/deliveries/${order.orderId}`} className={linkBtn}>배송 상세 보기</Link>}
              </div>
              <InfoTable rows={[
                // 직원은 자기 발주만 열 수 있어 번호만 보여 준다 (배송 상세는 같은 매장이면 볼 수 있다)
                ['발주번호', role === 'emp' ? <b>#{order.orderId}</b> : <Link to={`${base}/orders/${order.orderId}`} className="font-bold underline underline-offset-4">#{order.orderId}</Link>],
                ['발주한 사람', <PersonName name={order.requestUserName} />],
                ['발주한 때', formatDateTime(order.requestDate)],
                order.deliveryStatus && ['배송', <DeliveryStatusBadge status={order.deliveryStatus} />],
                order.deliveryStatus && ['매장 수령 확인', order.receivedAt ? <>{formatDateTime(order.receivedAt)} · <PersonName name={order.receivedByName} /></> : '아직 확인하지 않음'],
                order.resendShippedAt && ['다시 보낸 때', `${formatDateTime(order.resendShippedAt)} (매장이 받기 전)`],
              ]} />
            </section>
          )}

          {d.wrong?.items.length > 0 && (
            <section>
              <h3 className={h3}>잘못 온 상품</h3>
              <WrongTable items={d.wrong.items} showStock={isAdmin} />
              {d.wrong.sentAt && <p className="mt-2 text-sm text-slate-600">매장이 {formatDateTime(d.wrong.sentAt)}에 본사로 보냈습니다.{d.wrong.note && ` (${d.wrong.note})`}</p>}
            </section>
          )}

          {order?.lines.length > 0 && (
            <section>
              <h3 className={h3}>{d.wrong ? '주문한 품목별 수량' : '품목별 수량'}</h3>
              <LineTable lines={order.lines} showStock={isAdmin} stockIssue={stockIssue} />
            </section>
          )}

          {d.logs.length > 0 && (
            <section>
              <h3 className={h3}>처리 기록</h3>
              <ol className="border-t-2 border-slate-800">
                {d.logs.map((l, i) => (
                  <li key={i} className="border-b border-slate-200 px-4 py-3 text-sm">
                    <p className="text-slate-800 break-words">{l.message}</p>
                    <p className="mt-0.5 text-xs text-slate-500">{formatDateTime(l.createdAt)} · <PersonName name={l.actorName} /></p>
                  </li>
                ))}
              </ol>
            </section>
          )}
        </div>

        <aside className={`lg:sticky lg:top-24 space-y-5 ${isAdmin ? '' : 'order-first lg:order-none'}`}>
          <section className={`${card} p-5`}>
            <h3 className="text-base font-bold text-slate-900 mb-4">처리 단계</h3>
            <StepList steps={stepsOf(d)} closed={Boolean(CLOSED[r.status])} />
          </section>
          {isAdmin && r.canHandle && stockIssue && order && <IssueSettlePanel key={panelKey} detail={d} onDone={load} />}
          {r.canHandle && r.category === 'DEPOSIT_CHARGE' && (
            <button type="button" onClick={() => navigate(`/owner/deposit?charge=${r.amount}&request=${r.requestId}`,
              { state: { reason: `직원 요청(${r.requesterName}): ${r.content}` } })}
              className="w-full py-3 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700">
              {won(r.amount)} 본사에 충전 신청하기
            </button>
          )}
          {hasOwnerTask(r) && <OwnerTaskPanel key={r.requestId} request={r} onDone={load} />}
          {d.wrong?.canSend && <ReturnSendPanel requestId={r.requestId} wrong={d.wrong} onDone={load} />}
          {r.mine && r.status === 'REQUESTED' && <CancelPanel detail={d} onDone={load} />}
          {r.canHandle && !d.confirmed && <ReplyPanel detail={d} onDone={load} />}
        </aside>
      </div>
    </div>
  );
}
