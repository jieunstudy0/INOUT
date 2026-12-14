import { useState } from 'react';
import { Link } from 'react-router-dom';
import DashboardPanel from '../dashboard/DashboardPanel';
import { signedWon } from '../../utils/sales';

const FIRST = 10;

/** 상품별로 내보낸 수량과 금액. 받은 돈과 달리 본사가 승인해 내보낸 날 기준이다 */
export default function ItemSalesTable({ report }) {
  const [all, setAll] = useState(false);
  const { items } = report;
  const rows = all ? items : items.slice(0, FIRST);
  return (
    <DashboardPanel title="상품별" note="본사가 승인해 매장으로 내보낸 날 기준">
      {items.length === 0 ? <p className="py-6 text-sm text-center text-slate-500">이 기간에 내보낸 상품이 없습니다.</p> : (
        <div className="overflow-x-auto">
          <table className="min-w-full text-sm">
            <thead className="text-xs text-slate-500">
              <tr>
                {['상품', '수량', '공급 금액'].map((h, i) => (
                  <th key={h} className={`py-2 font-semibold whitespace-nowrap ${i === 0 ? 'text-left pr-3' : 'text-right pl-3'}`}>{h}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {rows.map((r) => (
                <tr key={r.itemId} className="border-t border-slate-100">
                  <td className="py-3 pr-3 min-w-[180px]">
                    <Link to={`/admin/stock/${r.itemId}`} className="font-semibold text-slate-800 hover:underline underline-offset-4">{r.itemName}</Link>
                  </td>
                  <td className="py-3 pl-3 text-right tabular-nums whitespace-nowrap text-slate-600">{r.quantity.toLocaleString('ko-KR')}{r.unit || '개'}</td>
                  <td className="py-3 pl-3 text-right tabular-nums whitespace-nowrap font-semibold text-slate-900">{signedWon(r.amount)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {items.length > FIRST && (
        <button type="button" onClick={() => setAll(!all)} className="mt-2 w-full py-2.5 text-sm font-semibold text-indigo-700 border-t border-slate-100 hover:underline">
          {all ? '접기' : `${items.length - FIRST}개 상품 더 보기`}
        </button>
      )}
    </DashboardPanel>
  );
}
