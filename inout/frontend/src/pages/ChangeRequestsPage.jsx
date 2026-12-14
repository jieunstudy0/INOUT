import { useState, useEffect, useCallback, useRef } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import { getStoreChangeRequests, getStoreChangeRequestCounts, getChangeRequestInbox, getChangeRequestCounts } from '../api/changeRequestApi';
import { DELIVERY_ISSUE_TYPES, OWNER_REQUEST_STEPS, REQUEST_STEPS } from '../utils/changeRequest';
import { formatDateTime } from '../utils/stockCount';
import Spinner from '../components/common/Spinner';
import EmptyState from '../components/common/EmptyState';
import LineTabs from '../components/common/LineTabs';
import Pagination from '../components/common/Pagination';
import PrefillNotice from '../components/assistant/PrefillNotice';
import ChangeRequestForm from '../components/request/ChangeRequestForm';
import RequestStatusPill from '../components/request/RequestStatusPill';

/**
 * 수정 요청 목록 (role = 'emp' | 'owner' | 'admin').
 * - 직원: 본사로 보낸 요청 / 점주에게 보낸 요청. 같은 매장 직원이 함께 본다
 * - 점주: 받은 요청(직원 → 점주, 처리할 것) / 직원이 본사로 보낸 요청 / 점주가 본사로 보낸 요청
 *   보낸 요청은 단계 탭으로 나눈다. 본사로: 요청 접수 → 수령 확인 → 본사 수량 확인 → 처리 완료, 점주에게: 요청 접수 → 처리 완료
 * - 본사: [매장 지원 → 매장 수정 요청 (이상 신고)] 받은 요청(매장 → 본사) 전부.
 *   종류 탭(전체 / 배송 이상 신고 / 상품 정보 오류)과 매장, 배송 이상의 세부 종류로 나눠 본다.
 *   ?category=DELIVERY_ISSUE&orderId= 로 오면 그 발주의 배송 이상 신고만, 처리된 것까지 모두 (배송 관리·수령 확인·알림에서 온다)
 *
 * 예치금 충전 요청은 여기에 섞지 않는다: 직원은 [예치금 → 충전 요청], 점주는 [예치금 → 직원 충전 요청]
 *
 * 한 줄을 누르면 요청 상세(/…/requests/:id)로 간다. 내용 보기와 처리는 거기서 한다.
 * 보는 조건과 쪽은 주소에 둔다: 상세를 보고 뒤로 와도 보던 목록 그대로다.
 */
const ADMIN_CATEGORY_TABS = [
  { key: '', label: '전체' },
  { key: 'DELIVERY_ISSUE', label: '배송 이상 신고' },
  { key: 'ITEM_INFO', label: '상품 정보 오류' },
];
/** 역할별 목록 버튼. view가 있으면 매장이 보낸 요청(서버 StoreRequestView), 없으면 받은 요청함 */
const BOXES = {
  emp: [
    { key: 'hq', label: '본사로 보낸 요청', view: 'TO_HQ', handler: 'HQ', canPickMine: true,
      desc: '배송 이상과 상품 정보 오류처럼 본사가 처리하는 요청입니다. 우리 매장 직원과 점주가 함께 봅니다.' },
    { key: 'owner', label: '점주에게 보낸 요청', view: 'TO_OWNER', handler: 'OWNER', canPickMine: true,
      desc: '매장 재고, 발주, 연차처럼 점주가 처리하는 요청입니다. 연차·내 정보 요청은 보낸 사람과 점주만 봅니다.' },
  ],
  owner: [
    { key: 'inbox', label: '받은 요청', desc: '직원이 점주에게 보낸 요청입니다. 여기서 처리합니다.' },
    { key: 'staff', label: '직원이 본사로 보낸 요청', view: 'TO_HQ_BY_EMPLOYEE', handler: 'HQ', desc: '본사가 처리하는 요청입니다. 어디까지 처리되었는지 여기서 봅니다.' },
    { key: 'sent', label: '점주가 본사로 보낸 요청', view: 'TO_HQ_BY_OWNER', handler: 'HQ', desc: '점주가 직접 남긴 요청입니다. 본사가 처리합니다.' },
  ],
  admin: [{ key: 'inbox' }],
};
const NONE = { content: [], totalPages: 0, totalElements: 0 };

export default function ChangeRequestsPage({ role = 'emp' }) {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const isAdmin = role === 'admin';
  const boxes = BOXES[role];
  const box = boxes.find((b) => b.key === params.get('tab')) || boxes[0];
  const view = box.view || '';
  const category = (isAdmin && params.get('category')) || '';
  const issuesView = category === 'DELIVERY_ISSUE';
  const orderId = issuesView ? Number(params.get('orderId')) || null : null;
  const storeId = (isAdmin && !orderId && Number(params.get('store'))) || null;
  const issueType = (issuesView && !orderId && params.get('type')) || '';
  const steps = box.handler === 'OWNER' ? OWNER_REQUEST_STEPS : REQUEST_STEPS;
  const step = (view && steps.find((s) => s.key === params.get('step'))) || null;
  const stepKey = step?.key || '';
  const mineOnly = Boolean(box.canPickMine) && params.get('mine') === '1';
  const wantsOpen = params.get('all') !== '1';
  const onlyOpen = !view && !orderId && wantsOpen;
  const page = Math.max(0, Math.floor(Number(params.get('page'))) || 0);
  const [data, setData] = useState(NONE);
  const [counts, setCounts] = useState([]);
  const [stepCounts, setStepCounts] = useState({});
  const [loading, setLoading] = useState(true);
  const [showForm, setShowForm] = useState(false);
  // AI 어시스턴트가 채운 요청으로 왔으면 작성 창을 그 내용으로 연다. 닫은 것은 다시 열지 않는다
  const { key: visit, state, search } = useLocation();
  const [closedVisit, setClosedVisit] = useState(null);
  const prefill = role !== 'admin' && !showForm && closedVisit !== visit ? state?.prefill : undefined;
  const latest = useRef(0);   // 늦게 온 예전 조건의 응답이 지금 목록을 덮지 않게 한다

  /** 조건을 바꾸면 첫 쪽으로 가고, 발주 한 건만 보던 것은 푼다 */
  const go = useCallback((next) => setParams((prev) => {
    const value = { ...Object.fromEntries(prev), page: '', orderId: '', ...next };
    return Object.fromEntries(Object.entries(value).filter(([, v]) => v).map(([k, v]) => [k, String(v)]));
  }), [setParams]);

  const load = useCallback(() => {
    const seq = ++latest.current;
    setLoading(true);
    // 점주가 받는 예치금 충전 요청은 [예치금 → 직원 충전 요청]에서 처리한다
    const filter = role === 'owner' ? { openOnly: onlyOpen, excludeCategory: 'DEPOSIT_CHARGE' }
      : { openOnly: onlyOpen, category, orderId, storeId, issueType };
    const list = view ? getStoreChangeRequests({ view, step: stepKey, mineOnly }, page) : getChangeRequestInbox(filter, page);
    list.then((d) => {
      if (seq !== latest.current) return;
      const next = { ...NONE, ...d };
      // 마지막 쪽의 하나 남은 요청을 처리했으면 앞 쪽으로 간다
      if (next.content.length === 0 && page > 0) { go({ page: Math.max(0, next.totalPages - 1) }); return; }
      setData(next);
    })
      .catch(() => { if (seq === latest.current) setData(NONE); })
      .finally(() => { if (seq === latest.current) setLoading(false); });
    if (view) getStoreChangeRequestCounts({ view, mineOnly }).then((c) => { if (seq === latest.current) setStepCounts(c || {}); }).catch(() => {});
    if (isAdmin) getChangeRequestCounts().then((rows) => { if (seq === latest.current) setCounts(rows || []); }).catch(() => {});
  }, [role, isAdmin, view, category, orderId, storeId, issueType, onlyOpen, stepKey, mineOnly, page, go]);

  useEffect(() => { load(); }, [load]);

  /** 새 요청을 보낸 뒤: 그 요청이 있는 목록을 연다. 이미 보고 있으면 다시 불러온다 */
  const showSent = (handler) => {
    if (prefill) navigate({ search }, { replace: true, state: null });   // 보낸 뒤 새로고침해도 같은 내용으로 다시 열리지 않게 지운다
    const target = boxes.findLast((b) => b.handler === handler) || box;   // 점주는 '점주가 본사로 보낸 요청'
    if (target === box && page === 0 && !step) load();
    else go({ tab: target === boxes[0] ? '' : target.key, step: '' });
  };

  const items = data.content;
  /** 지금 보는 기준(처리 안 된 것만 / 전부)으로 센 건수. 다른 칸에서 고른 조건은 함께 적용한다 */
  const countOf = (match) => counts.filter(match).reduce((n, c) => n + (wantsOpen ? c.open : c.total), 0);
  const inStore = (c) => !storeId || c.storeId === storeId;
  const inView = (c) => (!category || c.category === category) && (!issueType || c.issueType === issueType);
  const stores = [...new Map(counts.map((c) => [c.storeId, c.storeName]))];

  return (
    <div className="space-y-4 max-w-3xl mx-auto">
      <div className="flex items-end justify-between gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">{role === 'admin' ? '매장 수정 요청 (이상 신고)' : '수정 요청'}</h2>
          <p className="text-sm text-slate-500 mt-0.5">
            {role === 'admin' ? '매장에서 본사로 보낸 요청입니다. 배송 이상 신고(수량 부족·파손·오배송 등)는 [배송 이상 신고] 탭에서 모아 봅니다. 매장별로도 나눠 볼 수 있습니다.'
              : role === 'owner' ? '직원이 보낸 요청을 처리하고, 본사에 보낼 요청을 남길 수 있습니다.'
                : '현장에서 고칠 게 보이면 바로 남겨 주세요. 받는 곳은 요청 종류에 따라 정해집니다.'}
          </p>
        </div>
        {role !== 'admin' && (
          <button onClick={() => setShowForm(true)} className="shrink-0 px-4 py-2.5 text-sm font-semibold bg-slate-800 text-white rounded-xl hover:bg-slate-900">
            새 요청
          </button>
        )}
      </div>

      {/* 본사: 종류 탭 */}
      {isAdmin && (
        <LineTabs label="요청 종류" value={category} onChange={(key) => go({ category: key, type: '' })}
          tabs={ADMIN_CATEGORY_TABS.map((t) => ({ ...t, count: countOf((c) => inStore(c) && (!t.key || c.category === t.key)) }))} />
      )}

      {/* 배송 이상: 세부 종류로 나눠 보기 */}
      {issuesView && !orderId && (
        <div role="group" aria-label="이상 신고 종류" className="flex flex-wrap gap-2">
          {[{ value: '', label: '모든 신고' }, ...DELIVERY_ISSUE_TYPES].map((t) => (
            <button key={t.value} type="button" aria-pressed={issueType === t.value} onClick={() => go({ type: t.value })}
              className={`px-4 py-2 text-sm rounded-full border ${issueType === t.value
                ? 'bg-indigo-600 border-indigo-600 text-white font-semibold' : 'bg-white border-slate-300 text-slate-700 hover:bg-slate-50'}`}>
              {t.label} <span className="tabular-nums">{countOf((c) => inStore(c) && c.category === 'DELIVERY_ISSUE' && (!t.value || c.issueType === t.value))}</span>
            </button>
          ))}
        </div>
      )}

      {boxes.length > 1 && (
        <div className="space-y-2">
          <div role="group" aria-label="요청 목록" className="flex w-full sm:w-fit gap-1 p-1 bg-slate-100 rounded-xl">
            {boxes.map((b) => (
              <button key={b.key} type="button" aria-pressed={box === b} onClick={() => go({ tab: b === boxes[0] ? '' : b.key, step: '' })}
                className={`flex-1 sm:flex-none px-2 sm:px-4 py-2 text-sm font-semibold rounded-lg break-keep ${box === b ? 'bg-white shadow-sm text-slate-800' : 'text-slate-600 hover:text-slate-800'}`}>
                {b.label}
              </button>
            ))}
          </div>
          <p className="text-sm text-slate-600 break-keep">{box.desc}</p>
        </div>
      )}

      {view && (
        <div className="space-y-3">
          <LineTabs label="처리 단계" value={stepKey} onChange={(key) => go({ step: key })}
            tabs={[{ key: '', label: '전체', count: steps.reduce((n, s) => n + (stepCounts[s.key] || 0), 0) },
              ...steps.map((s) => ({ key: s.key, label: s.label, count: stepCounts[s.key] || 0 }))]} />
          {step && <p className="text-sm text-slate-600 break-keep">{step.hint}</p>}
        </div>
      )}

      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        {orderId ? (
          <span className="inline-flex items-center gap-2 px-3 py-1.5 text-xs rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
            발주 #{orderId}의 신고만 보는 중
            <button type="button" onClick={() => go({})} className="font-semibold underline">신고 전체 보기</button>
          </span>
        ) : (
          <p className="text-sm text-slate-600" aria-live="polite">{!loading && <>총 <b className="text-slate-900">{data.totalElements}건</b></>}</p>
        )}
        {box.canPickMine && (
          <label className="ml-auto flex items-center gap-2 text-sm text-slate-600">
            <input type="checkbox" checked={mineOnly} onChange={(e) => go({ mine: e.target.checked ? '1' : '' })} /> 내가 보낸 것만
          </label>
        )}
        {!view && !orderId && (
          <div className="ml-auto flex flex-wrap items-center justify-end gap-x-4 gap-y-2">
            <label className="flex items-center gap-2 text-sm text-slate-600">
              <input type="checkbox" checked={onlyOpen} onChange={(e) => go({ all: e.target.checked ? '' : '1' })} /> 처리 안 된 것만
            </label>
            {isAdmin && (
              <select aria-label="매장" value={storeId || ''} onChange={(e) => go({ store: e.target.value })}
                className="h-11 px-3 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:border-indigo-600">
                <option value="">모든 매장 ({countOf(inView)})</option>
                {stores.map(([id, name]) => (
                  <option key={id} value={id}>{name} ({countOf((c) => c.storeId === id && inView(c))})</option>
                ))}
              </select>
            )}
          </div>
        )}
      </div>

      {role === 'owner' && !view && (
        <button type="button" onClick={() => navigate('/owner/deposit/requests')}
          className="w-full flex items-center justify-between gap-3 px-4 py-3 rounded-xl bg-indigo-50/60 text-left text-sm text-slate-700 hover:bg-indigo-50">
          <span>직원의 <b className="text-indigo-700">예치금 충전 요청</b>은 [예치금 → 직원 충전 요청]에서 처리합니다.</span>
          <span className="shrink-0 text-indigo-700">바로 가기 →</span>
        </button>
      )}

      {loading ? (
        <div className="flex justify-center py-20"><Spinner size="lg" /></div>
      ) : items.length === 0 ? (
        <EmptyState message={orderId ? `발주 #${orderId}에 들어온 이상 신고가 없습니다.`
          : storeId || issueType ? '조건에 맞는 요청이 없습니다.'
            : issuesView ? '처리할 이상 신고가 없습니다.'
            : !view ? '처리할 요청이 없습니다.' : step ? `'${step.label}' 단계의 요청이 없습니다.` : '보낸 요청이 없습니다.'} />
      ) : (
        <ul className="space-y-2">
          {items.map((r) => (
            <li key={r.requestId} className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
              <Link to={`/${role}/requests/${r.requestId}`} className="block px-4 py-3 hover:bg-slate-50 focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-500">
                <div className="flex items-center justify-between gap-2">
                  <span className="flex items-center gap-1.5 min-w-0">
                    {r.issueTypeLabel && (
                      <span className="shrink-0 px-1.5 py-0.5 rounded-[10px] text-[11px] bg-rose-50 text-rose-600">{r.issueTypeLabel}</span>
                    )}
                    {r.amount != null && (
                      <span className="shrink-0 px-1.5 py-0.5 rounded-[10px] text-[11px] bg-indigo-50 text-indigo-600 tabular-nums">
                        {Number(r.amount).toLocaleString('ko-KR')}원
                      </span>
                    )}
                    <span className="text-sm font-semibold text-slate-800 truncate">{r.title}</span>
                  </span>
                  <RequestStatusPill status={r.status} />
                </div>
                <div className="text-xs text-slate-500 mt-1 break-keep sm:truncate">
                  {isAdmin && <b className="font-semibold text-slate-700">{r.storeName} · </b>}
                  {!isAdmin && <b className="font-semibold text-slate-700">{r.requestedByOwner ? '점주' : '직원'} {r.requesterName} · </b>}
                  {r.categoryLabel}{r.refLabel ? ` · ${r.refLabel}` : ''} · {isAdmin && `${r.requesterName} · `}{formatDateTime(r.createdAt)}
                </div>
              </Link>
            </li>
          ))}
        </ul>
      )}

      {!loading && <Pagination page={page} totalPages={data.totalPages} onPageChange={(p) => go({ page: p })} />}

      {showForm && (
        <ChangeRequestForm role={role} onClose={() => setShowForm(false)} onDone={showSent} />
      )}
      {prefill && (
        <>
          <ChangeRequestForm key={visit} role={role} preset={prefill} onClose={() => setClosedVisit(visit)} onDone={showSent} />
          <PrefillNotice action="보내세요." className="fixed top-1 inset-x-2 mx-auto w-fit z-50 pointer-events-none !py-1.5 !text-[13px]" />
        </>
      )}
    </div>
  );
}
