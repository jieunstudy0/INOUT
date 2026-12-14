import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { getFactoryOverview, getFactoryCandidates, connectFactoryItems, disconnectFactoryItems, resumeFactory } from '../api/stockApi';
import { Toast } from '../utils/toast';
import { confirmDialog } from '../utils/dialog';
import { stockBadge, BADGE_TONE_CLS } from '../utils/stockStatus';
import ModalFrame, { ModalButtons } from '../components/common/ModalFrame';
import ProductionStepButton from '../components/order/ProductionStepButton';
import ProductionCancelButton from '../components/order/ProductionCancelButton';
import FactoryFormModal from '../components/stock/FactoryFormModal';
import FactoryPauseModal from '../components/stock/FactoryPauseModal';
import Spinner from '../components/common/Spinner';

const cardCls = 'bg-white rounded-2xl border border-slate-200 shadow-sm';
const subBtn = 'px-3 py-2 text-sm font-semibold rounded-xl border border-slate-300 bg-white text-slate-700 hover:bg-slate-50 disabled:opacity-40';
const mainBtn = 'px-4 py-2 text-sm font-semibold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-40';
const stepBtn = 'mt-2 w-full py-2 text-sm font-semibold rounded-xl border border-indigo-600 text-indigo-600 bg-white hover:bg-indigo-50 disabled:opacity-50';
const thCls = 'px-4 py-3 text-left text-xs font-semibold text-slate-500 whitespace-nowrap';
const chipCls = (on) => `px-3 py-1.5 text-sm font-semibold rounded-full border ${on ? 'border-indigo-600 bg-indigo-600 text-white' : 'border-slate-300 bg-white text-slate-700 hover:bg-slate-50'}`;
const STAGES = [
  { key: 'WAITING', label: '생산 대기', hint: '공장이 만들기 시작하면 [생산 시작]' },
  { key: 'IN_PROGRESS', label: '생산 중', hint: '공장이 물건을 보내면 [공장 출고]' },
  { key: 'SHIPPED', label: '공장 출고', hint: '본사 창고에 도착하면 [입고 검수]' },
];
const toggled = (set, id) => {
  const next = new Set(set);
  if (!next.delete(id)) next.add(id);
  return next;
};

function dueText({ daysLeft, expectedDate }) {
  if (daysLeft < 0) return `예정일 ${-daysLeft}일 지남`;
  if (daysLeft === 0) return '오늘 입고 예정';
  const [, month, day] = expectedDate.split('-').map(Number);
  return `${month}월 ${day}일 입고 예정`;
}

/** 할 일 카드 — 생산 요청 하나. 카드에서 바로 다음 단계로 넘긴다 */
function TodoCard({ request, showFactory, onChanged }) {
  const navigate = useNavigate();
  const late = request.daysLeft < 0;
  const shown = request.lines.filter((l) => l.remaining > 0);
  return (
    <li className={`rounded-xl border bg-white p-3 ${late ? 'border-rose-400' : 'border-slate-200'}`}>
      <Link to={`/admin/inbound/${request.orderId}`} className="text-xs text-slate-500 hover:text-indigo-600 hover:underline">
        #{request.orderId}{showFactory && ` · ${request.factoryName}`}
      </Link>
      <ul className="mt-1">
        {shown.map((l) => (
          <li key={l.orderDetailId} className="text-sm font-semibold text-slate-800 break-keep">
            {l.itemName} <span className="whitespace-nowrap">{l.remaining.toLocaleString()}개</span>
            {l.remaining < l.quantity && <span className="ml-1 text-xs font-normal text-slate-500 whitespace-nowrap">(요청 {l.quantity.toLocaleString()}개 중 남음)</span>}
          </li>
        ))}
      </ul>
      <p className={`mt-1 text-xs ${late ? 'font-semibold text-rose-600' : 'text-slate-500'}`}>{dueText(request)}</p>
      {request.stage === 'SHIPPED' ? (
        <button type="button" className={stepBtn} onClick={() => navigate(`/admin/inbound/${request.orderId}`, { state: { openInbound: true } })}>입고 검수</button>
      ) : (
        <ProductionStepButton orderId={request.orderId} factoryName={request.factoryName} stage={request.stage} lines={request.lines}
          onChanged={onChanged} className={stepBtn} />
      )}
      <ProductionCancelButton orderId={request.orderId} factoryName={request.factoryName} stage={request.stage} onChanged={onChanged}
        className="mt-1 w-full py-1.5 text-xs font-semibold text-slate-500 hover:text-rose-600" />
    </li>
  );
}

/** 상품 연결 창 — 여러 상품을 한 번에 이 공장에 연결한다. 다른 공장의 상품은 옮긴다고 확인을 받는다 */
function ConnectItemsModal({ factory, onClose, onConnected }) {
  const [items, setItems] = useState(null);
  const [keyword, setKeyword] = useState('');
  const [picked, setPicked] = useState(() => new Set());
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let alive = true;
    getFactoryCandidates(factory.vendorId)
      .then((d) => alive && setItems(d || []))
      .catch(() => alive && setItems([]));
    return () => { alive = false; };
  }, [factory.vendorId]);

  const kw = keyword.trim().toLowerCase();
  const shown = (items || []).filter((i) => !kw || `${i.name} ${i.categoryName}`.toLowerCase().includes(kw));
  const toggle = (id) => setPicked((prev) => {
    const next = new Set(prev);
    if (!next.delete(id)) next.add(id);
    return next;
  });

  const submit = async () => {
    const moving = items.filter((i) => picked.has(i.itemId) && i.factoryId != null);
    if (moving.length > 0) {
      const ok = await confirmDialog(`다른 공장의 상품 ${moving.length}개를 ${factory.name}(으)로 옮길까요?`, {
        title: '공장 변경 확인',
        details: moving.map((i) => ({ label: i.name, value: `${i.factoryName} → ${factory.name}` })),
        notes: ['상품 하나는 공장 한 곳에서만 만듭니다.', '이미 낸 생산 요청은 원래 공장에서 그대로 진행됩니다.'],
        confirmLabel: '옮겨서 연결',
        danger: false,
      });
      if (!ok) return;
    }
    setBusy(true);
    try {
      await connectFactoryItems(factory.vendorId, [...picked], moving.length > 0);
      Toast.success(`상품 ${picked.size}개를 연결했습니다.`);
      onConnected();
    } catch { /* 오류 문구는 인터셉터가 보여 준다 */ }
    finally { setBusy(false); }
  };

  return (
    <ModalFrame title="생산 상품 연결" subtitle={`${factory.name}에서 만들 상품을 골라 주세요`} size="lg" onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onClose} onConfirm={submit} busy={busy} disabled={picked.size === 0}
        confirmLabel={picked.size ? `${picked.size}개 연결` : '연결'} />}>
      {items === null ? <div className="py-10 flex justify-center"><Spinner /></div> : (
        <>
          <input type="search" value={keyword} onChange={(e) => setKeyword(e.target.value)} placeholder="상품명이나 분류로 찾기" aria-label="상품 찾기"
            className="w-full px-3 py-2.5 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30" />
          <ul className="max-h-80 overflow-y-auto rounded-xl border border-slate-200 divide-y divide-slate-100">
            {shown.length === 0 && <li className="px-4 py-8 text-center text-sm text-slate-500">{items.length === 0 ? '연결할 상품이 없습니다.' : '찾는 상품이 없습니다.'}</li>}
            {shown.map((i) => (
              <li key={i.itemId}>
                <label className="flex items-center gap-3 px-4 py-2.5 cursor-pointer hover:bg-slate-50">
                  <input type="checkbox" checked={picked.has(i.itemId)} onChange={() => toggle(i.itemId)} className="w-4 h-4 accent-indigo-600" />
                  <span className="flex-1 min-w-0 text-sm text-slate-800 truncate">{i.name}</span>
                  <span className="shrink-0 text-xs text-slate-500">{i.factoryName ? `지금 ${i.factoryName}` : i.categoryName}</span>
                </label>
              </li>
            ))}
          </ul>
        </>
      )}
    </ModalFrame>
  );
}

/**
 * [상품·재고 › 공장] — 급한 순서로 본다: 1) 오늘 할 일(진행 중인 생산 요청) 2) 더 만들어야 할 상품 3) 생산 상품 전체.
 * 카페 프랜차이즈의 공장은 보통 한두 곳이라 공장마다 화면을 나누지 않는다. 두 곳 이상이면 위의 [전체 · 공장] 필터로 거른다.
 * 상품의 생산 공장은 상품 상세에서 정하는 것과 같은 값이고, 생산 요청은 [입고 요청 작성]을 상품이 채워진 채로 연다.
 */
export default function FactoryAdmPage() {
  const navigate = useNavigate();
  const [params, setParams] = useSearchParams();
  const [data, setData] = useState(null);     // { factories, requests, items }
  const [failed, setFailed] = useState(false);
  const [skipped, setSkipped] = useState(() => new Set());   // 더 만들어야 할 상품 중 이번에 빼고 요청할 것
  const [picked, setPicked] = useState(() => new Set());     // 생산 상품 전체에서 고른 것
  const [category, setCategory] = useState(null);
  const [modal, setModal] = useState(null);   // 'create' | 'edit' | 'connect' | 'pause' | null
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => getFactoryOverview()
    .then((d) => { setData(d); setFailed(false); setPicked(new Set()); })
    .catch(() => setFailed(true)), []);
  useEffect(() => { load(); }, [load]);

  if (!data) {
    return failed ? (
      <div className={`${cardCls} max-w-7xl mx-auto px-6 py-14 text-center`}>
        <p className="text-sm text-slate-600">공장 정보를 불러오지 못했습니다.</p>
        <button type="button" onClick={load} className={`${subBtn} mt-3`}>다시 불러오기</button>
      </div>
    ) : <div className="py-24 flex justify-center"><Spinner size="lg" /></div>;
  }

  const { factories } = data;
  const several = factories.length > 1;
  // 고른 공장. 한 곳뿐이면 그곳, 여러 곳이고 고르지 않았으면 null(전체)
  const factory = several ? factories.find((f) => String(f.vendorId) === params.get('id')) || null : factories[0] || null;
  const ofFactory = (x) => !factory || x.factoryId === factory.vendorId;
  const requests = data.requests.filter(ofFactory);
  const items = data.items.filter(ofFactory);
  const lowItems = items.filter((i) => i.low);
  const toMake = lowItems.filter((i) => !skipped.has(i.itemId));
  const categories = [...new Set(items.map((i) => i.categoryName))].sort((a, b) => a.localeCompare(b, 'ko'));
  const activeCategory = categories.includes(category) ? category : null;
  const shownItems = activeCategory ? items.filter((i) => i.categoryName === activeCategory) : items;

  const pausedFactories = (factory ? [factory] : factories).filter((f) => f.paused);
  // 공장이 무엇을 만드는 곳인지는 연결된 상품의 분류로 보여 준다
  const makes = (f) => [...new Set(data.items.filter((i) => i.factoryId === f.vendorId).map((i) => i.categoryName))].sort((a, b) => a.localeCompare(b, 'ko')).join(', ');

  const resume = async (f) => {
    const ok = await confirmDialog(`${f.name}의 생산을 다시 시작할까요?`, {
      title: '생산 재개',
      notes: ['이 공장의 상품은 다시 공장이 기본 공급처가 됩니다.', '멈춘 동안 협력사에 낸 요청은 그대로 들어옵니다.'],
      confirmLabel: '생산 재개',
      danger: false,
    });
    if (!ok) return;
    setBusy(true);
    try {
      await resumeFactory(f.vendorId);
      Toast.success(`${f.name}의 생산을 재개했습니다.`);
      await load();
    } catch { /* 오류 문구는 인터셉터가 보여 준다 */ }
    finally { setBusy(false); }
  };

  const chooseFactory = (id) => { setParams(id ? { id: String(id) } : {}, { replace: true }); setPicked(new Set()); };
  const requestProduction = (ids) => navigate(`/admin/inbound/new?make=${ids.join(',')}`);

  const disconnect = async () => {
    const targets = items.filter((i) => picked.has(i.itemId));
    const ok = await confirmDialog(`상품 ${targets.length}개의 연결을 풀까요?`, {
      title: '생산 상품 연결 해제',
      details: targets.map((i) => ({ label: i.name, value: i.categoryName })),
      notes: ['이 상품은 앞으로 이 공장에 생산 요청을 낼 수 없습니다. 다시 연결하면 됩니다.', '이미 낸 생산 요청은 그대로 진행됩니다.'],
      confirmLabel: '연결 해제',
    });
    if (!ok) return;
    setBusy(true);
    try {
      await disconnectFactoryItems(factory.vendorId, targets.map((i) => i.itemId));
      Toast.success(`상품 ${targets.length}개의 연결을 풀었습니다.`);
      await load();
    } catch { /* 오류 문구는 인터셉터가 보여 준다 */ }
    finally { setBusy(false); }
  };

  return (
    <div className="space-y-5 max-w-7xl mx-auto">
      <div className="flex items-start justify-between flex-wrap gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">공장</h2>
          <p className="text-sm text-slate-500 mt-0.5">
            {factory ? `${factory.name}${makes(factory) ? ` · ${makes(factory)}` : ''} · 생산 ${factory.leadTimeDays}일${factory.phone ? ` · ${factory.phone}` : ''}`
              : several ? `공장 ${factories.length}곳의 할 일과 생산 상품` : '본사가 직접 운영하는 공장의 할 일과 생산 상품'}
          </p>
        </div>
        <div className="flex gap-2">
          {factory && !factory.paused && <button type="button" onClick={() => setModal('pause')} className={subBtn}>생산 중단</button>}
          {factory && <button type="button" onClick={() => setModal('edit')} className={subBtn}>정보 수정</button>}
          <button type="button" onClick={() => setModal('create')} className={subBtn}>+ 공장 등록</button>
        </div>
      </div>

      {several && (
        <div role="group" aria-label="공장으로 거르기" className="flex gap-2 flex-wrap">
          <button type="button" aria-pressed={!factory} onClick={() => chooseFactory(null)} className={chipCls(!factory)}>전체</button>
          {factories.map((f) => (
            <button key={f.vendorId} type="button" aria-pressed={factory?.vendorId === f.vendorId} onClick={() => chooseFactory(f.vendorId)}
              className={chipCls(factory?.vendorId === f.vendorId)}>{f.name}{f.paused && ' (중단)'}</button>
          ))}
        </div>
      )}

      {pausedFactories.map((f) => (
        <div key={f.vendorId} role="status" className="rounded-2xl border border-rose-300 bg-rose-50 px-5 py-4 flex items-center justify-between flex-wrap gap-3">
          <div>
            <p className="text-sm font-bold text-rose-800">{f.name} 생산 중단 중 · {f.pauseReason}</p>
            <p className="text-sm text-rose-800 mt-0.5">
              {f.resumeDate ? `재개 예정일 ${f.resumeDate}` : '재개 예정일 미정'} · 이 공장의 상품은 지금 주 협력사가 기본 공급처입니다.
            </p>
          </div>
          <button type="button" onClick={() => resume(f)} disabled={busy} className={subBtn}>생산 재개</button>
        </div>
      ))}

      {factories.length === 0 ? (
        <div className={`${cardCls} px-6 py-14 text-center`}>
          <p className="text-sm font-semibold text-slate-700">등록된 공장이 없습니다.</p>
          <p className="text-sm text-slate-500 mt-1">공장을 등록하고 만들 상품을 연결하면 생산 요청을 낼 수 있습니다.</p>
        </div>
      ) : (
        <>
          <section className={`${cardCls} p-5`} aria-labelledby="todo-title">
            <div className="flex items-baseline justify-between gap-3">
              <h3 id="todo-title" className="text-base font-bold text-slate-800">오늘 할 일</h3>
              <p className="text-sm text-slate-500">진행 중 {requests.length}건
                {requests.some((r) => r.daysLeft < 0) && <span className="ml-1 font-semibold text-rose-600">· 예정일 지남 {requests.filter((r) => r.daysLeft < 0).length}건</span>}
              </p>
            </div>
            {requests.length === 0 ? (
              <p className="pt-4 text-sm text-slate-500">진행 중인 생산 요청이 없습니다.</p>
            ) : (
              <div className="mt-3 grid md:grid-cols-3 gap-3">
                {STAGES.map((s) => {
                  const list = requests.filter((r) => r.stage === s.key);
                  return (
                    <div key={s.key} className="rounded-xl bg-slate-50 p-3">
                      <h4 className="text-sm font-bold text-slate-700">{s.label} <span className="text-indigo-600">{list.length}</span></h4>
                      <p className="text-xs text-slate-500 mt-0.5">{s.hint}</p>
                      {list.length > 0 && (
                        <ul className="mt-2 space-y-2">
                          {list.map((r) => <TodoCard key={r.orderId} request={r} showFactory={several && !factory} onChanged={load} />)}
                        </ul>
                      )}
                    </div>
                  );
                })}
              </div>
            )}
          </section>

          <section className={`${cardCls} p-5`} aria-labelledby="low-title">
            <div className="flex items-center justify-between flex-wrap gap-3">
              <div>
                <h3 id="low-title" className="text-base font-bold text-slate-800">더 만들어야 할 상품 {lowItems.length > 0 && <span className="text-rose-600">{lowItems.length}</span>}</h3>
                <p className="text-xs text-slate-500 mt-0.5">본사 재고에 들어올 것을 더해도 안전재고 이하인 상품입니다.</p>
              </div>
              {lowItems.length > 0 && (
                <button type="button" disabled={toMake.length === 0} onClick={() => requestProduction(toMake.map((i) => i.itemId))} className={mainBtn}>
                  {toMake.length}개 {pausedFactories.length > 0 ? '입고 요청' : '생산 요청'}
                </button>
              )}
            </div>
            {lowItems.length === 0 ? (
              <p className="pt-4 text-sm text-slate-500">{items.length === 0 ? '연결된 생산 상품이 없습니다.' : '부족한 상품이 없습니다.'}</p>
            ) : (
              <ul className="mt-3 divide-y divide-slate-100 border-t border-slate-100">
                {lowItems.map((i) => {
                  const badge = stockBadge(i.currentStock, i.minStockLevel);
                  return (
                    <li key={i.itemId}>
                      <label className="flex items-center gap-3 py-2.5 cursor-pointer flex-wrap">
                        <input type="checkbox" checked={!skipped.has(i.itemId)} onChange={() => setSkipped((p) => toggled(p, i.itemId))} className="w-4 h-4 accent-indigo-600" />
                        <span className="flex-1 min-w-[9rem] text-sm font-semibold text-slate-800">{i.name}{several && !factory && <span className="ml-2 text-xs font-normal text-slate-500">{i.factoryName}</span>}</span>
                        <span className="text-sm text-slate-600">재고 {i.currentStock.toLocaleString()} + 들어올 것 {i.onOrder.toLocaleString()} / 안전재고 {i.minStockLevel.toLocaleString()}</span>
                        <span className={`px-2 py-0.5 rounded-full text-xs font-semibold ${BADGE_TONE_CLS[badge.tone]}`}>{badge.label}</span>
                      </label>
                    </li>
                  );
                })}
              </ul>
            )}
          </section>

          <section className={`${cardCls} overflow-hidden`} aria-labelledby="all-title">
            <div className="p-5 space-y-3">
              <div className="flex items-center justify-between flex-wrap gap-3">
                <div>
                  <h3 id="all-title" className="text-base font-bold text-slate-800">생산 상품 전체</h3>
                  {!factory && <p className="text-xs text-slate-500 mt-0.5">상품을 연결하거나 풀려면 위에서 공장을 골라 주세요.</p>}
                </div>
                <div className="flex gap-2 flex-wrap">
                  {factory && <button type="button" onClick={() => setModal('connect')} className={subBtn}>+ 상품 연결</button>}
                  {factory && <button type="button" onClick={disconnect} disabled={busy || picked.size === 0} className={subBtn}>연결 해제</button>}
                  <button type="button" onClick={() => requestProduction([...picked])} disabled={busy || picked.size === 0} className={subBtn}>
                    생산 요청{picked.size ? ` (${picked.size})` : ''}
                  </button>
                </div>
              </div>
              {categories.length > 1 && (
                <div role="group" aria-label="분류로 거르기" className="flex gap-2 flex-wrap">
                  {[null, ...categories].map((c) => (
                    <button key={c || 'all'} type="button" aria-pressed={activeCategory === c} onClick={() => { setCategory(c); setPicked(new Set()); }} className={chipCls(activeCategory === c)}>
                      {c || '전체'} {(c ? items.filter((i) => i.categoryName === c) : items).length}
                    </button>
                  ))}
                </div>
              )}
            </div>
            {items.length === 0 ? (
              <p className="px-6 py-10 text-center text-sm text-slate-500 border-t border-slate-100">연결된 상품이 없습니다.{factory && ' [+ 상품 연결]에서 이 공장이 만들 상품을 골라 주세요.'}</p>
            ) : (
              <div className="overflow-x-auto border-t border-slate-200">
                <table className="w-full">
                  <thead className="bg-slate-50">
                    <tr>
                      <th className="pl-5 w-10 text-left">
                        <input type="checkbox" aria-label="보이는 상품 모두 고르기" checked={shownItems.every((i) => picked.has(i.itemId))}
                          onChange={(e) => setPicked(e.target.checked ? new Set(shownItems.map((i) => i.itemId)) : new Set())} className="w-4 h-4 accent-indigo-600" />
                      </th>
                      {['상품', ...(several && !factory ? ['공장'] : []), '분류', '본사 재고', '안전재고', '들어올 것', '상태'].map((h) => <th key={h} className={thCls}>{h}</th>)}
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {shownItems.map((i) => {
                      const badge = stockBadge(i.currentStock, i.minStockLevel);
                      return (
                        <tr key={i.itemId} className={picked.has(i.itemId) ? 'bg-indigo-50/50' : 'hover:bg-slate-50'}>
                          <td className="pl-5"><input type="checkbox" aria-label={`${i.name} 고르기`} checked={picked.has(i.itemId)} onChange={() => setPicked((p) => toggled(p, i.itemId))} className="w-4 h-4 accent-indigo-600" /></td>
                          <td className="px-4 py-3 text-sm min-w-[11rem]"><Link to={`/admin/stock/${i.itemId}`} className="font-semibold text-slate-800 hover:text-indigo-600 hover:underline">{i.name}</Link></td>
                          {several && !factory && <td className="px-4 py-3 text-sm text-slate-600 whitespace-nowrap">{i.factoryName}</td>}
                          <td className="px-4 py-3 text-sm text-slate-600 whitespace-nowrap">{i.categoryName}</td>
                          <td className="px-4 py-3 text-sm text-slate-800">{i.currentStock.toLocaleString()}</td>
                          <td className="px-4 py-3 text-sm text-slate-600">{i.minStockLevel.toLocaleString()}</td>
                          <td className="px-4 py-3 text-sm text-slate-600">{i.onOrder.toLocaleString()}</td>
                          <td className="px-4 py-3"><span className={`inline-flex px-2 py-0.5 rounded-full text-xs font-semibold whitespace-nowrap ${BADGE_TONE_CLS[badge.tone]}`}>{badge.label}</span></td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}

      {modal === 'create' && <FactoryFormModal onClose={() => setModal(null)} onSaved={(f) => { setModal(null); chooseFactory(f.vendorId); load(); }} />}
      {modal === 'pause' && factory && (
        <FactoryPauseModal factory={factory} openCount={requests.filter((r) => r.stage !== 'SHIPPED').length}
          onClose={() => setModal(null)} onPaused={() => { setModal(null); load(); }} />
      )}
      {modal === 'edit' && factory && <FactoryFormModal factory={factory} onClose={() => setModal(null)} onSaved={() => { setModal(null); load(); }} />}
      {modal === 'connect' && factory && <ConnectItemsModal factory={factory} onClose={() => setModal(null)} onConnected={() => { setModal(null); load(); }} />}
    </div>
  );
}
