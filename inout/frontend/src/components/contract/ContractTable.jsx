import { Link, useNavigate } from 'react-router-dom';
import { CONTRACT_STATUS, periodText, wageText } from '../../utils/contract';

export function ContractStatusBadge({ status }) {
  const meta = CONTRACT_STATUS[status] || { label: status, cls: 'bg-slate-100 text-slate-600' };
  return <span className={`inline-block px-2.5 py-1 rounded-full text-xs font-semibold whitespace-nowrap ${meta.cls}`}>{meta.label}</span>;
}

/** 근로계약서 목록 표. 줄 어디를 눌러도 상세로 간다. showWorker·showStore: 직원·매장 칸 */
export default function ContractTable({ rows, role, showWorker = false, showStore = false }) {
  const navigate = useNavigate();
  const td = 'px-4 py-3.5 align-middle text-sm';
  const heads = [showWorker && '직원', showStore && '매장', '계약 기간', '임금', '작성 / 체결', '상태'].filter(Boolean);
  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-x-auto">
      <table className="min-w-full">
        <thead className="bg-slate-50">
          <tr>{heads.map((h) => <th key={h} className="px-4 py-3 text-left text-xs font-semibold text-slate-500 whitespace-nowrap">{h}</th>)}</tr>
        </thead>
        <tbody className="divide-y divide-slate-100">
          {rows.map((c) => {
            const href = `/${role}/contracts/${c.id}`;
            const period = periodText(c.startDate, c.endDate);
            const link = (text) => <Link to={href} onClick={(e) => e.stopPropagation()} aria-label={`${c.workerName} 근로계약서 상세`} className="font-semibold text-indigo-700 hover:underline underline-offset-4">{text}</Link>;
            return (
              <tr key={c.id} onClick={() => navigate(href)} className="cursor-pointer hover:bg-indigo-50/40 transition-colors">
                {showWorker && <td className={`${td} whitespace-nowrap`}>{link(c.workerName)}</td>}
                {showStore && <td className={`${td} text-slate-700 whitespace-nowrap`}>{c.storeName}</td>}
                <td className={`${td} text-slate-800 whitespace-nowrap`}>{showWorker ? period : link(period)}{c.previousId && <span className="ml-2 text-xs text-slate-500">변경 계약</span>}</td>
                <td className={`${td} text-slate-800 tabular-nums whitespace-nowrap`}>{wageText(c.wageType, c.wage)}</td>
                <td className={`${td} text-xs text-slate-600 whitespace-nowrap`}>{new Date(c.createdAt).toLocaleDateString('ko-KR')} / {c.completedAt ? new Date(c.completedAt).toLocaleDateString('ko-KR') : '-'}</td>
                <td className={td}><ContractStatusBadge status={c.status} /></td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}
