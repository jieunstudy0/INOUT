import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { getItemCosts, saveItemCost } from '../../../api/salesApi';
import EmptyState from '../../../components/common/EmptyState';
import ListSearch from '../../../components/common/ListSearch';
import Spinner from '../../../components/common/Spinner';
import { DepositPageHeader } from '../../../components/deposit/DepositShared';
import { costWon, marginText, signedWon } from '../../../utils/sales';
import { Toast } from '../../../utils/toast';

const MAX_COST = 100_000_000;
const INPUT = 'w-28 h-10 px-3 text-sm text-right tabular-nums border rounded-lg bg-white focus:outline-none focus:border-indigo-600';

const missing = (row) => row.suppliers.length === 0 || row.suppliers.some((s) => s.unitCost == null);
const textOf = (cost) => (cost == null ? '' : String(cost));
const isCost = (text) => text === '' || (/^\d+$/.test(text) && Number(text) <= MAX_COST);

function CostInput({ label, value, onChange }) {
  return (
    <input type="text" inputMode="numeric" aria-label={label} placeholder="원가 없음" value={value}
      onChange={(e) => onChange(e.target.value.replace(/[,\s]/g, ''))} aria-invalid={!isCost(value)}
      className={`${INPUT} ${isCost(value) ? 'border-slate-300' : 'border-rose-500'}`} />
  );
}

/** 상품 하나. 고친 칸이 있을 때만 [저장]이 나온다 */
function CostRow({ row, onSaved }) {
  const [edits, setEdits] = useState({});   // { 공급처 번호 또는 'stock': 적은 글자 }
  const [busy, setBusy] = useState(false);
  const shown = (key, cost) => edits[key] ?? textOf(cost);
  const edit = (key, cost) => (text) => setEdits((prev) => {
    const next = { ...prev, [key]: text };
    if (text === textOf(cost)) delete next[key];   // 원래 값으로 돌려놓으면 고친 것이 아니다
    return next;
  });
  const changed = Object.keys(edits).length > 0;
  // 재고 원가는 비울 수 없다: 이미 나간 물건의 원가를 낸 값이라 '모름'으로 되돌리지 않는다
  const valid = Object.entries(edits).every(([key, text]) => isCost(text) && !(key === 'stock' && text === ''));

  const save = async (e) => {
    e.preventDefault();
    if (!changed || !valid || busy) return;
    setBusy(true);
    try {
      const saved = await saveItemCost(row.itemId, {
        stockCost: edits.stock == null ? null : Number(edits.stock),
        costs: row.suppliers.filter((s) => edits[s.vendorId] != null)
          .map((s) => ({ vendorId: s.vendorId, unitCost: edits[s.vendorId] === '' ? null : Number(edits[s.vendorId]) })),
      });
      setEdits({});
      onSaved(saved);
      Toast.success(`${row.itemName}의 원가를 저장했습니다.`);
    } catch { /* interceptor */ } finally {
      setBusy(false);
    }
  };

  return (
    <li>
      <form onSubmit={save} className="p-4 sm:px-5 flex flex-wrap items-start gap-x-6 gap-y-3">
        <div className="flex-1 min-w-[190px]">
          <Link to={`/admin/stock/${row.itemId}`} className="text-sm font-semibold text-slate-900 hover:underline underline-offset-4">{row.itemName}</Link>
          <p className="mt-1 text-xs text-slate-500">{row.categoryName} · 매장 공급가 {signedWon(row.unitPrice)}</p>
        </div>

        <div className="space-y-2">
          {row.suppliers.length === 0 && <p className="text-sm text-slate-500">공급처가 없습니다. <Link to={`/admin/stock/${row.itemId}`} className="text-indigo-700 underline underline-offset-4">상품에서 정하기</Link></p>}
          {row.suppliers.map((s) => {
            const text = shown(s.vendorId, s.unitCost);
            const over = isCost(text) && text !== '' && Number(text) > row.unitPrice;
            return (
              <div key={s.vendorId} className="flex flex-wrap items-center gap-2 text-sm">
                <span className="w-44 text-slate-700">{s.name}<span className="block text-xs text-slate-500">{s.factory ? '자체 공장 · 생산 원가' : '협력사 · 매입가'}</span></span>
                <CostInput label={`${row.itemName} ${s.name} 원가`} value={text} onChange={edit(s.vendorId, s.unitCost)} />
                <span className={`w-28 text-xs ${over ? 'text-rose-600' : 'text-slate-500'}`}>
                  {over ? '공급가보다 비쌉니다' : text !== '' && isCost(text) && `이익률 ${marginText(row.unitPrice - Number(text), row.unitPrice)}`}
                </span>
              </div>
            );
          })}
        </div>

        <div className="text-sm">
          <p className="text-xs text-slate-500">지금 재고 {row.currentStock.toLocaleString('ko-KR')}{row.unit || '개'}의 평균 원가</p>
          <div className="mt-1 flex items-center gap-2">
            {row.stockCost == null
              ? <span className="h-10 flex items-center text-slate-500">{costWon(null)}</span>
              : <CostInput label={`${row.itemName} 지금 재고의 원가`} value={shown('stock', row.stockCost)} onChange={edit('stock', row.stockCost)} />}
            <button type="submit" disabled={!changed || !valid || busy}
              className={`h-10 px-4 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-40 ${changed ? '' : 'invisible'}`}>
              저장
            </button>
          </div>
        </div>
      </form>
    </li>
  );
}

/** 본사 [매출 › 원가 관리] (/admin/sales/costs) — 상품을 어디서 얼마에 들여오는지 적는다. 공급 매출의 이익과 입고 요청 금액이 이 값으로 나온다 */
export default function ItemCostAdmPage() {
  const [rows, setRows] = useState();   // undefined = 불러오는 중, null = 실패
  const [params, setParams] = useSearchParams();
  const value = { q: params.get('q') || '', only: params.get('only') === 'missing' ? 'missing' : '' };

  useEffect(() => {
    let live = true;
    getItemCosts().then((list) => { if (live) setRows(list); }).catch(() => { if (live) setRows(null); });
    return () => { live = false; };
  }, []);

  const search = (next) => setParams({ ...(next.q && { q: next.q }), ...(next.only && { only: next.only }) }, { replace: true });
  const replaceRow = (saved) => setRows((list) => list.map((r) => (r.itemId === saved.itemId ? saved : r)));
  const word = value.q.toLowerCase();
  const found = (rows || []).filter((r) => (!value.only || missing(r))
    && (!word || [r.itemName, r.categoryName, ...r.suppliers.map((s) => s.name)].some((t) => t.toLowerCase().includes(word))));

  return (
    <div className="space-y-5">
      <DepositPageHeader title="원가 관리" description="상품을 하나 들여오는 데 드는 값입니다. 공급 매출의 이익과 입고 요청 금액을 이 값으로 계산합니다." />
      <ul className="list-disc pl-5 text-sm text-slate-600 space-y-1 break-keep">
        <li>여기서 고친 값은 다음 입고 요청부터 쓰입니다. 이미 보낸 요청과 지난 이익은 바뀌지 않습니다.</li>
        <li>재고의 평균 원가는 물건을 받을 때마다 저절로 다시 계산합니다. 잘못 적었을 때만 직접 고쳐 주세요.</li>
      </ul>

      {rows === undefined && <div className="flex justify-center py-20"><Spinner size="lg" /></div>}
      {rows === null && <EmptyState message="상품 원가를 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요." />}
      {rows && (
        <>
          <ListSearch value={value} onChange={search} placeholder="상품·분류·공급처" total={found.length}
            note={value.only ? null : <> · 원가가 빈 상품 {rows.filter(missing).length.toLocaleString()}개</>}
            selects={[{ key: 'only', label: '원가 상태', all: '모든 상품', options: [['missing', '원가가 빈 상품만']] }]} />
          {found.length === 0 ? <EmptyState message={value.only && !value.q ? '모든 상품의 원가를 적었습니다.' : '조건에 맞는 상품이 없습니다.'} /> : (
            <ul className="bg-white rounded-2xl border border-slate-200 divide-y divide-slate-100">
              {found.map((r) => <CostRow key={r.itemId} row={r} onSaved={replaceRow} />)}
            </ul>
          )}
        </>
      )}
    </div>
  );
}
