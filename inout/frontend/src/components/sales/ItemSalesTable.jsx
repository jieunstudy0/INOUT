import { useState } from 'react';
import { Link } from 'react-router-dom';
import DashboardPanel from '../dashboard/DashboardPanel';
import { costWon, marginText, signedWon } from '../../utils/sales';

const FIRST = 10;
const SORTS = {
  amount: { label: '공급 금액순', by: (r) => r.goods.amount },
  // 이익을 모르는 상품은 맨 뒤로
  profit: { label: '이익순', by: (r) => r.goods.profit ?? -Infinity },
};

/** 상품별로 내보낸 수량·금액·원가·이익. 받은 돈과 달리 본사가 승인해 내보낸 날 기준이다 */
export default function ItemSalesTable({ items }) {
  const [all, setAll] = useState(false);
  const [sort, setSort] = useState('amount');
  const sorted = [...items].sort((a, b) => { const x = SORTS[sort].by(a); const y = SORTS[sort].by(b); return x === y ? 0 : y - x; });
  const rows = all ? sorted : sorted.slice(0, FIRST);
  const num = 'py-3 pl-3 text-right tabular-nums whitespace-nowrap';
  return (
    <DashboardPanel title="상품별" note="본사가 승인해 매장으로 내보낸 상품 기준">
      {items.length === 0 ? <p className="py-6 text-sm text-center text-slate-500">이 기간에 내보낸 상품이 없습니다.</p> : (
        <>
          <div className="flex justify-end">
            <select aria-label="정렬" value={sort} onChange={(e) => setSort(e.target.value)}
              className="h-9 px-2 text-sm border border-slate-300 rounded-lg bg-white focus:outline-none focus:border-indigo-600">
              {Object.entries(SORTS).map(([key, s]) => <option key={key} value={key}>{s.label}</option>)}
            </select>
          </div>
          <div className="overflow-x-auto">
            <table className="min-w-full text-sm">
              <thead className="text-xs text-slate-500">
                <tr>
                  {['상품', '수량', '공급 금액', '원가', '이익', '이익률'].map((h, i) => (
                    <th key={h} className={`py-2 font-semibold whitespace-nowrap ${i === 0 ? 'text-left pr-3' : 'text-right pl-3'}`}>{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {rows.map((r) => {
                  const { amount, unknownAmount, cost, profit } = r.goods;
                  return (
                    <tr key={r.itemId} className="border-t border-slate-100">
                      <td className="py-3 pr-3 min-w-[180px]">
                        <Link to={`/admin/stock/${r.itemId}`} className="font-semibold text-slate-800 hover:underline underline-offset-4">{r.itemName}</Link>
                      </td>
                      <td className={`${num} text-slate-600`}>{r.quantity.toLocaleString('ko-KR')}{r.unit || '개'}</td>
                      <td className={`${num} font-semibold text-slate-900`}>
                        {signedWon(amount)}
                        {cost != null && unknownAmount !== 0 && <span className="block text-xs font-normal text-slate-500">{signedWon(unknownAmount)}은 원가 없음</span>}
                      </td>
                      <td className={`${num} text-slate-600`}>{costWon(cost)}</td>
                      <td className={`${num} font-semibold ${profit < 0 ? 'text-rose-600' : 'text-slate-900'}`}>{profit == null ? '-' : signedWon(profit)}</td>
                      <td className={`${num} text-slate-600`}>{marginText(profit, amount - unknownAmount)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </>
      )}
      {items.length > FIRST && (
        <button type="button" onClick={() => setAll(!all)} className="mt-2 w-full py-2.5 text-sm font-semibold text-indigo-700 border-t border-slate-100 hover:underline">
          {all ? '접기' : `${items.length - FIRST}개 상품 더 보기`}
        </button>
      )}
    </DashboardPanel>
  );
}
