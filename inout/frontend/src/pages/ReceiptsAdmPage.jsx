import { Fragment, useState, useEffect, useCallback } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { getReceiptStores, getStoreReceipts, resendShortage } from '../api/deliveryApi';
import { Toast } from '../utils/toast';
import { confirmDialog } from '../utils/dialog';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import AuthImage from '../components/common/AuthImage';
import { DEFAULT_ITEM_IMAGE } from '../utils/images';
import { formatDateTime } from '../utils/stockCount';

const PAGE_SIZE = 10;
const VIEWS = [{ key: 'stores', label: '지점별' }, { key: 'orders', label: '발주별' }];
const cardCls = 'bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden';
const thCls = 'px-4 py-3 text-left text-[11px] font-semibold text-slate-500 whitespace-nowrap';
const pill = (tone) => `inline-flex px-2 py-0.5 text-[11px] font-semibold rounded-full border whitespace-nowrap ${{
  rose: 'bg-rose-50 text-rose-700 border-rose-200',
  green: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  sky: 'bg-sky-50 text-sky-700 border-sky-200',
  amber: 'bg-amber-50 text-amber-700 border-amber-200',
}[tone]}`;

function Pagination({ page, totalPages, onPageChange }) {
  if (totalPages <= 1) return null;
  const start = Math.max(0, page - 2);
  const end = Math.min(totalPages, start + 5);
  const pages = Array.from({ length: end - start }, (_, i) => start + i);
  const base = 'w-8 h-8 flex items-center justify-center rounded-lg text-sm font-medium transition-colors';
  return (
    <div className="flex items-center gap-1 justify-center">
      <button disabled={page === 0} onClick={() => onPageChange(page - 1)} className={`${base} ${page === 0 ? 'text-slate-300' : 'text-slate-500 hover:bg-slate-100'}`}>&lt;</button>
      {pages.map((p) => (
        <button key={p} onClick={() => onPageChange(p)} className={`${base} ${p === page ? 'bg-indigo-600 text-white' : 'text-slate-600 hover:bg-slate-100'}`}>{p + 1}</button>
      ))}
      <button disabled={page >= totalPages - 1} onClick={() => onPageChange(page + 1)} className={`${base} ${page >= totalPages - 1 ? 'text-slate-300' : 'text-slate-500 hover:bg-slate-100'}`}>&gt;</button>
    </div>
  );
}

/** 지점별: 지점마다 확인할 것이 얼마나 있는지. 지점을 누르면 그 지점만 거른 발주별로 간다 */
function StoresView({ stores, onPick }) {
  if (stores === null) return <div className="flex justify-center py-20"><Spinner size="lg" /></div>;
  if (stores.length === 0) return <div className={cardCls}><EmptyState message="아직 매장 배송이 없습니다." /></div>;
  const count = (n) => (n > 0 ? <span className="font-semibold text-rose-600">{n.toLocaleString()}건</span> : <span className="text-slate-500">없음</span>);
  return (
    <div className={cardCls}>
      <div className="overflow-x-auto">
        <table className="min-w-full divide-y divide-slate-200">
          <thead className="bg-slate-50">
            <tr>{['지점', '덜 받은 발주', '처리 안 한 신고', '수령 확인', '최근 수령'].map((h) => <th key={h} className={thCls}>{h}</th>)}</tr>
          </thead>
          <tbody className="divide-y divide-slate-100">
            {stores.map((s) => (
              <tr key={s.storeId} tabIndex={0} aria-label={`${s.storeName} 수령 확인 보기`} onClick={() => onPick(s.storeId)}
                onKeyDown={(e) => { if (e.key === 'Enter') onPick(s.storeId); }}
                className="cursor-pointer hover:bg-indigo-50/40 focus:outline-none focus-visible:bg-indigo-50/60">
                <td className="px-4 py-3.5 text-sm font-semibold text-slate-800 whitespace-nowrap">{s.storeName}</td>
                <td className="px-4 py-3.5 text-sm">{count(s.shortCount)}</td>
                <td className="px-4 py-3.5 text-sm">{count(s.openIssueCount)}</td>
                <td className="px-4 py-3.5 text-sm text-slate-600">{s.receiptCount.toLocaleString()}건</td>
                <td className="px-4 py-3.5 text-sm text-slate-600 whitespace-nowrap">{s.lastReceivedAt ? formatDateTime(s.lastReceivedAt) : '아직 없음'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

/** 발주별: 확인할 것이 있는 발주 먼저. 행을 누르면 품목별 수량과 보충 발송이 펼쳐진다 */
function OrdersView({ stores, orderId, storeId, shortOnly, onFilter, onChanged }) {
  const navigate = useNavigate();
  const [page, setPage] = useState(0);
  const [data, setData] = useState(null);
  const [openIds, setOpenIds] = useState(() => new Set(orderId ? [orderId] : []));
  // 보충 발송 입력: 열어 둔 발주 id와 품목별 수량
  const [resendFor, setResendFor] = useState(null);
  const [resendQty, setResendQty] = useState({});
  const [sending, setSending] = useState(false);

  const load = useCallback(() => getStoreReceipts({ orderId, storeId, shortOnly, page, size: PAGE_SIZE })
    .then((res) => setData(res || { content: [], totalPages: 0, totalElements: 0 }))
    .catch(() => setData({ content: [], totalPages: 0, totalElements: 0 })), [orderId, storeId, shortOnly, page]);
  useEffect(() => { load(); }, [load]);

  const toggle = (id) => setOpenIds((prev) => {
    const next = new Set(prev);
    if (!next.delete(id)) next.add(id);
    return next;
  });

  const openResend = (r) => {
    const init = {};
    r.lines.filter((l) => l.remainingShortQty > 0).forEach((l) => { init[l.orderDetailId] = String(l.remainingShortQty); });
    setResendQty(init);
    setResendFor(r.orderId);
  };

  const submitResend = async (r) => {
    const targets = r.lines.filter((l) => l.remainingShortQty > 0);
    const bad = targets.find((l) => {
      const v = Number(resendQty[l.orderDetailId]);
      return resendQty[l.orderDetailId] === '' || Number.isNaN(v) || v < 0 || v > l.remainingShortQty;
    });
    if (bad) return Toast.warning(`[${bad.itemName}] 보충 수량은 0 ~ ${bad.remainingShortQty}개로 입력해 주세요.`);
    const items = targets.map((l) => ({ orderDetailId: l.orderDetailId, quantity: Number(resendQty[l.orderDetailId]) }));
    const sendLines = items.filter((i) => i.quantity > 0);
    if (sendLines.length === 0) return Toast.warning('보낼 수량을 1개 이상 입력해 주세요.');
    const summary = targets.filter((l) => Number(resendQty[l.orderDetailId]) > 0)
      .map((l) => `· ${l.itemName} ${resendQty[l.orderDetailId]}개`).join('\n');
    if (!await confirmDialog(`${r.storeName || '매장'}에 부족분을 보충 발송합니다.\n${summary}\n\n본사 재고에서 빠지고, 매장이 받으면 매장 재고에 더해집니다.`)) return;
    setSending(true);
    try {
      await resendShortage(r.orderId, items);
      Toast.success('부족분을 보충 발송했습니다. 매장 [수령 확인]에 보충분으로 뜹니다.');
      setResendFor(null);
      load();
      onChanged();
    } catch (err) {
      if (err?.resultCode === 'RESEND_IN_PROGRESS') load();
    } finally {
      setSending(false);
    }
  };

  return (
    <>
      <div className="flex flex-wrap items-center justify-end gap-2">
        {data && <span className="mr-auto text-sm text-slate-600">총 <b className="text-slate-900">{(data.totalElements || 0).toLocaleString()}건</b></span>}
        {orderId ? (
          <span className="inline-flex items-center gap-2 px-3 py-1.5 text-xs rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
            발주 #{orderId}만 보는 중
            <button type="button" onClick={() => onFilter({})} className="font-semibold underline">전체 보기</button>
          </span>
        ) : (
          <>
            <select aria-label="지점 고르기" value={storeId ?? ''} onChange={(e) => onFilter({ storeId: e.target.value, shortOnly })}
              className="px-3 py-2 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30">
              <option value="">모든 지점</option>
              {[...(stores || [])].sort((x, y) => x.storeName.localeCompare(y.storeName, 'ko')).map((s) => <option key={s.storeId} value={s.storeId}>{s.storeName}</option>)}
            </select>
            {[{ key: false, label: '전체' }, { key: true, label: '덜 받은 것만' }].map((t) => (
              <button key={String(t.key)} type="button" aria-pressed={shortOnly === t.key} onClick={() => onFilter({ storeId, shortOnly: t.key })}
                className={`px-3 py-1.5 text-sm font-semibold rounded-full border ${shortOnly === t.key ? 'border-indigo-600 bg-indigo-600 text-white' : 'border-slate-300 bg-white text-slate-700 hover:bg-slate-50'}`}>
                {t.label}
              </button>
            ))}
          </>
        )}
      </div>

      {!data ? (
        <div className="flex justify-center py-20"><Spinner size="lg" /></div>
      ) : data.content.length === 0 ? (
        <div className={cardCls}>
          <EmptyState message={orderId ? `발주 #${orderId}은(는) 아직 매장에서 수령 확인하지 않았습니다.`
            : shortOnly ? '덜 받은 품목이 있는 수령 확인이 없습니다.' : '매장에서 수령 확인한 배송이 없습니다.'} />
        </div>
      ) : (
        <div className={cardCls}>
          <div className="overflow-x-auto">
            <table className="min-w-full divide-y divide-slate-200">
              <thead className="bg-slate-50">
                <tr>{['발주번호', '지점', '받은 때', '확인한 사람', '발주 / 받음', '상태', ''].map((h) => <th key={h || 'open'} className={thCls}>{h}</th>)}</tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {data.content.map((r) => {
                  const open = openIds.has(r.orderId);
                  return (
                    <Fragment key={r.deliveryId}>
                      <tr onClick={() => toggle(r.orderId)} className={`cursor-pointer ${open ? 'bg-indigo-50/40' : 'hover:bg-indigo-50/40'}`}>
                        <td className="px-4 py-3.5 text-sm font-semibold text-slate-800 whitespace-nowrap">#{r.orderId}</td>
                        <td className="px-4 py-3.5 text-sm text-slate-800 whitespace-nowrap">{r.storeName || '지점 없음'}</td>
                        <td className="px-4 py-3.5 text-sm text-slate-600 whitespace-nowrap">{formatDateTime(r.receivedAt)}</td>
                        <td className="px-4 py-3.5 text-sm text-slate-600 whitespace-nowrap">{r.receivedByName || '-'}</td>
                        <td className="px-4 py-3.5 text-sm text-slate-600 whitespace-nowrap">
                          {r.orderedTotal} / <span className={r.receivedTotal < r.orderedTotal ? 'font-semibold text-rose-600' : ''}>{r.receivedTotal}</span>
                          <span className="ml-1 text-xs text-slate-500">({r.itemCount}품목)</span>
                        </td>
                        <td className="px-4 py-3.5">
                          <div className="flex items-center gap-1 flex-wrap">
                            {r.shortItemCount > 0 ? <span className={pill('rose')}>덜 받은 품목 {r.shortItemCount}개</span> : <span className={pill('green')}>모두 받음</span>}
                            {r.resendShippedAt && <span className={pill('sky')}>보충 발송 중</span>}
                            {r.issueCount > 0 && <span className={pill('amber')}>이상 신고 {r.issueCount}건{r.openIssueCount > 0 ? ` (미처리 ${r.openIssueCount})` : ''}</span>}
                          </div>
                        </td>
                        <td className="px-4 py-3.5 text-right">
                          <button type="button" aria-expanded={open} aria-label={`발주 #${r.orderId} 품목 ${open ? '접기' : '보기'}`}
                            onClick={(e) => { e.stopPropagation(); toggle(r.orderId); }} className="text-xs font-semibold text-slate-600 whitespace-nowrap">{open ? '접기' : '품목 보기'}</button>
                        </td>
                      </tr>
                      {open && (
                        <tr>
                          <td colSpan={7} className="p-0 bg-slate-50/50">
                            <div className="px-4 py-4 space-y-3 sticky left-0 w-[calc(100vw-4rem)] md:w-auto">
                              <div className="overflow-x-auto">
                                <table className="min-w-full text-sm">
                                  <thead className="text-xs text-slate-500">
                                    <tr>
                                      <th className="py-1.5 text-left font-semibold">품목</th>
                                      <th className="py-1.5 pl-4 text-right whitespace-nowrap font-semibold">발주</th>
                                      <th className="py-1.5 pl-4 text-right whitespace-nowrap font-semibold">받음</th>
                                      <th className="py-1.5 pl-4 text-right whitespace-nowrap font-semibold">차이</th>
                                      <th className="py-1.5 pl-4 text-right whitespace-nowrap font-semibold">보충</th>
                                    </tr>
                                  </thead>
                                  <tbody className="divide-y divide-slate-100">
                                    {r.lines.map((l) => {
                                      const diff = l.receivedQty == null ? null : l.receivedQty - l.orderedQty;
                                      return (
                                        <tr key={l.orderDetailId}>
                                          <td className="py-2">
                                            <div className="flex items-center gap-2">
                                              <AuthImage src={l.imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt="" loading="lazy"
                                                className="w-9 h-9 rounded-[8px] object-cover bg-slate-50 border border-slate-200" />
                                              <span className="text-slate-800">{l.itemName}</span>
                                            </div>
                                          </td>
                                          <td className="py-2 pl-4 text-right tabular-nums">{l.orderedQty}{l.unitDescription ? ` ${l.unitDescription}` : ''}</td>
                                          <td className="py-2 pl-4 text-right tabular-nums font-semibold">{l.receivedQty ?? <span className="text-xs font-normal text-slate-400">기록 없음</span>}</td>
                                          <td className={`py-2 pl-4 text-right tabular-nums font-semibold ${diff < 0 ? 'text-rose-600' : 'text-slate-400'}`}>
                                            {diff == null ? '-' : diff < 0 ? diff : '0'}
                                          </td>
                                          <td className="py-2 pl-4 text-right text-xs whitespace-nowrap">
                                            {l.resendPendingQty > 0 ? <span className="font-semibold text-sky-700">{l.resendPendingQty}개 보내는 중</span>
                                              : l.resentQty > 0 ? <span className="text-slate-500">{l.resentQty}개 보냄</span>
                                                : l.refundedQty > 0 ? null : <span className="text-slate-300">-</span>}
                                            {l.refundedQty > 0 && <span className="block text-slate-500">{l.refundedQty}개 환불</span>}
                                          </td>
                                        </tr>
                                      );
                                    })}
                                  </tbody>
                                </table>
                              </div>
                              <div className="text-xs text-slate-500">
                                발주한 사람 {r.requestUserName || '-'}
                                {r.trackingNumber ? ` · ${r.carrier || ''} ${r.trackingNumber}` : ''}
                                {r.deliveredAt ? ` · 배송 완료 ${formatDateTime(r.deliveredAt)}` : ''}
                              </div>
                              {r.resendShippedAt && (
                                <p className="px-3 py-2 rounded-xl bg-sky-50 text-xs text-sky-800">
                                  {formatDateTime(r.resendShippedAt)}에 부족분을 보충 발송했습니다. 매장이 [수령 확인]에서 받으면 받은 만큼 매장 재고에 더해집니다.
                                </p>
                              )}

                              {resendFor === r.orderId && (
                                <div className="rounded-xl border border-indigo-200 bg-indigo-50/40 p-3 space-y-2">
                                  <p className="text-xs font-semibold text-slate-700">보충 발송 수량 (본사 재고에서 빠집니다)</p>
                                  {r.lines.filter((l) => l.remainingShortQty > 0).map((l) => (
                                    <div key={l.orderDetailId} className="flex items-center justify-between gap-3">
                                      <span className="text-sm text-slate-800 truncate">{l.itemName}</span>
                                      <span className="flex items-center gap-2 shrink-0">
                                        <span className="text-xs text-slate-500">부족 {l.remainingShortQty}</span>
                                        <input type="number" inputMode="numeric" min="0" max={l.remainingShortQty}
                                          value={resendQty[l.orderDetailId] ?? ''}
                                          onChange={(e) => setResendQty((prev) => ({ ...prev, [l.orderDetailId]: e.target.value }))}
                                          aria-label={`${l.itemName} 보충 수량`}
                                          className="w-20 px-2 py-1.5 text-sm text-right border border-slate-300 rounded-lg focus:outline-none focus:ring-2 focus:ring-indigo-500/40" />
                                      </span>
                                    </div>
                                  ))}
                                  <div className="flex gap-2 pt-1">
                                    <button type="button" disabled={sending} onClick={() => submitResend(r)}
                                      className="px-4 py-2 text-xs font-bold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
                                      {sending ? '보내는 중...' : '보충 발송'}
                                    </button>
                                    <button type="button" onClick={() => setResendFor(null)}
                                      className="px-3 py-2 text-xs font-semibold rounded-lg border border-slate-200 text-slate-600 hover:bg-slate-50">
                                      취소
                                    </button>
                                  </div>
                                </div>
                              )}

                              <div className="flex flex-wrap gap-2">
                                {r.resendableItemCount > 0 && !r.resendShippedAt && resendFor !== r.orderId && (
                                  <button type="button" onClick={() => openResend(r)}
                                    className="px-3 py-1.5 text-xs font-bold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700">
                                    부족분 보충 발송
                                  </button>
                                )}
                                <button type="button" onClick={() => navigate(`/admin/orders/${r.orderId}`)}
                                  className="px-3 py-1.5 text-xs font-semibold rounded-lg border border-slate-200 text-slate-600 hover:bg-slate-50">
                                  발주 상세
                                </button>
                                {r.issueCount > 0 && (
                                  <button type="button" onClick={() => navigate(`/admin/requests?category=DELIVERY_ISSUE&orderId=${r.orderId}`)}
                                    className="px-3 py-1.5 text-xs font-semibold rounded-lg bg-amber-50 text-amber-700 border border-amber-200 hover:bg-amber-100">
                                    이상 신고 {r.issueCount}건 보기
                                  </button>
                                )}
                              </div>
                            </div>
                          </td>
                        </tr>
                      )}
                    </Fragment>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {data && <Pagination page={page} totalPages={data.totalPages || 0} onPageChange={setPage} />}
    </>
  );
}

/**
 * 본사 [발주·배송 → 수령 확인] (/admin/receipts).
 * 첫 화면은 지점별 요약이고, 지점을 누르면 그 지점만 거른 발주별(?view=orders&storeId=)로 간다. 고른 값은 주소에 남아 새로고침·뒤로 가기에도 유지된다.
 * 배송 관리·수정 요청에서 ?orderId= 로 오면 그 발주 한 건이 펼쳐진 채로 보인다.
 */
export default function ReceiptsAdmPage() {
  const [params, setParams] = useSearchParams();
  const [stores, setStores] = useState(null);
  const orderId = Number(params.get('orderId')) || null;
  const view = orderId || params.get('view') === 'orders' ? 'orders' : 'stores';
  const storeId = /^\d+$/.test(params.get('storeId') || '') ? Number(params.get('storeId')) : null;
  const shortOnly = params.get('short') === '1';

  const loadStores = useCallback(() => getReceiptStores().then((d) => setStores(d || [])).catch(() => setStores([])), []);
  useEffect(() => { loadStores(); }, [loadStores]);

  const showOrders = (filter = {}) => {
    const next = { view: 'orders' };
    if (filter.storeId != null && filter.storeId !== '') next.storeId = String(filter.storeId);
    if (filter.shortOnly) next.short = '1';
    setParams(next);
  };

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div>
        <h2 className="text-xl font-bold text-slate-800">수령 확인</h2>
        <p className="text-sm text-slate-500 mt-0.5">
          {view === 'stores' ? '지점마다 확인할 것을 모았습니다. 지점을 누르면 그 지점의 수령 확인만 봅니다.'
            : '매장에서 [수령 확인]을 마친 배송입니다. 덜 받았거나 처리하지 않은 신고가 있는 발주가 먼저 나옵니다.'}
        </p>
      </div>

      <div role="tablist" aria-label="수령 확인 보기" className="flex flex-wrap border-b border-slate-200">
        {VIEWS.map((v) => (
          <button key={v.key} type="button" role="tab" aria-selected={view === v.key} onClick={() => (v.key === 'orders' ? showOrders() : setParams({}))}
            className={`relative px-4 py-3 text-[15px] transition-colors ${view === v.key ? 'text-slate-900 font-semibold' : 'text-slate-600 hover:text-slate-900'}`}>
            {v.label}
            <span className={`absolute left-4 right-4 -bottom-px h-[3px] bg-indigo-600 transition-opacity ${view === v.key ? 'opacity-100' : 'opacity-0'}`} />
          </button>
        ))}
      </div>

      {view === 'stores'
        ? <StoresView stores={stores} onPick={(id) => showOrders({ storeId: id })} />
        // 거르는 값이 바뀌면 첫 쪽부터 새로 시작한다
        : <OrdersView key={`${orderId}-${storeId}-${shortOnly}`} stores={stores} orderId={orderId} storeId={storeId} shortOnly={shortOnly}
          onFilter={showOrders} onChanged={loadStores} />}
    </div>
  );
}
