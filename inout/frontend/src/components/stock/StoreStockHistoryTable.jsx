import { formatDateTime } from '../../utils/stockCount';

/**
 * 매장 재고 상세의 최근 이력 표 (직원·점주 공용).
 * 본사 상품 상세의 최근 이력과 같은 칸: 일시 · 구분 · 수량(늘면 +, 줄면 −) · 처리 후 · 메모 · 처리자.
 */
export default function StoreStockHistoryTable({ history }) {
  if (!history || history.length === 0) {
    return <p className="text-sm text-slate-400 py-6 text-center">이력이 없습니다.</p>;
  }
  return (
    <div className="mt-3 rounded-[10px] border border-slate-200 overflow-x-auto">
      <table className="min-w-full text-sm">
        <thead className="bg-slate-50 text-xs text-slate-500">
          <tr>
            <th className="px-4 py-2.5 text-left whitespace-nowrap">일시</th>
            <th className="px-4 py-2.5 text-left whitespace-nowrap">구분</th>
            <th className="px-4 py-2.5 text-right whitespace-nowrap">수량</th>
            <th className="px-4 py-2.5 text-right whitespace-nowrap">처리 후</th>
            <th className="px-4 py-2.5 text-left whitespace-nowrap">메모</th>
            <th className="px-4 py-2.5 text-left whitespace-nowrap">처리자</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {history.map((h) => (
            <tr key={h.historyId}>
              <td className="px-4 py-2.5 text-slate-500 whitespace-nowrap">{formatDateTime(h.createdAt)}</td>
              <td className="px-4 py-2.5 whitespace-nowrap">{h.type}</td>
              <td className={`px-4 py-2.5 text-right tabular-nums font-semibold whitespace-nowrap ${changeColor(h.changeQty)}`}>
                {formatChange(h.changeQty)}
              </td>
              <td className="px-4 py-2.5 text-right tabular-nums font-semibold text-slate-900 whitespace-nowrap">
                {h.resultQty != null ? h.resultQty.toLocaleString() : '-'}
              </td>
              <td className="px-4 py-2.5 text-slate-600 min-w-[12rem]">{h.memo || '-'}</td>
              <td className="px-4 py-2.5 text-slate-600 whitespace-nowrap">{h.userName || '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function changeColor(n) {
  if (n > 0) return 'text-emerald-600';
  if (n < 0) return 'text-rose-600';
  return 'text-slate-500';
}

/** 늘면 +3, 줄면 −3(빼기 기호), 그대로면 0 */
function formatChange(n) {
  if (n == null) return '-';
  if (n === 0) return '0';
  return `${n > 0 ? '+' : '−'}${Math.abs(n).toLocaleString()}`;
}
