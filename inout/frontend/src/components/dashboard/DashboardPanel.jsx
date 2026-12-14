import { Link } from 'react-router-dom';
import Spinner from '../common/Spinner';
import { LOAD_FAILED } from '../../utils/dashboardTask';

const TONE = {
  navy: 'bg-indigo-50 text-indigo-700',
  teal: 'bg-emerald-100 text-emerald-600',
  orange: 'bg-amber-100 text-amber-600',
  red: 'bg-rose-50 text-rose-600',
};

/**
 * 대시보드 카드 한 칸. link: { to, label } — 제목 오른쪽의 전체 보기.
 * part: 이 칸이 쓰는 값 (useParts). 불러오는 중(undefined)과 실패(null)는 여기서 보여 주고, 값이 있을 때만 children을 그린다
 */
export default function DashboardPanel({ title, note, link, part = true, className = '', children }) {
  return (
    <section className={`min-w-0 bg-white rounded-2xl border border-slate-200 p-4 sm:p-5 ${className}`}>
      <div className="flex items-baseline justify-between gap-3 mb-2">
        <h3 className="text-base font-semibold text-slate-900">{title}</h3>
        {note && <span className="text-xs text-slate-500 text-right">{note}</span>}
        {link && <Link to={link.to} className="shrink-0 text-sm text-indigo-500 hover:underline">{link.label}</Link>}
      </div>
      {part === undefined && <div className="py-8 flex justify-center"><Spinner size="sm" /></div>}
      {part === null && <p className="py-6 text-sm text-center text-slate-500">{LOAD_FAILED}</p>}
      {part != null && children}
    </section>
  );
}

export function Tag({ tone = 'navy', children }) {
  return <span className={`shrink-0 px-2 py-1 rounded-lg text-xs whitespace-nowrap ${TONE[tone]}`}>{children}</span>;
}

/** 목록 한 줄. 줄 전체를 누르면 to로 간다. action은 줄과 따로 눌리는 버튼 */
export function Row({ to, tag, title, sub, right, action }) {
  return (
    <li className="flex items-center gap-2 border-t border-slate-100 first:border-t-0">
      <Link to={to} className="flex-1 min-w-0 flex items-center gap-3 min-h-14 py-2.5 rounded-lg hover:bg-slate-50">
        {tag}
        <span className="flex-1 min-w-0">
          <span className="block text-sm text-slate-800 line-clamp-2">{title}</span>
          {sub && <span className="block mt-0.5 text-xs text-slate-500">{sub}</span>}
        </span>
        {right}
      </Link>
      {action}
    </li>
  );
}

/** 줄 오른쪽에 붙는 버튼 모양. 줄 전체가 눌리므로 따로 눌리지는 않는다 */
export function RowButton({ primary, children }) {
  return (
    <span className={`shrink-0 px-3 py-2 rounded-lg text-sm whitespace-nowrap border border-indigo-600 ${
      primary ? 'bg-indigo-600 text-white' : 'bg-white text-indigo-600'}`}>{children}</span>
  );
}

/** 할 일이 없는 종류는 크게 두지 않고 아래에 한 줄로 모은다. items: [{ key, title, unit, to }] */
export function ZeroLine({ items }) {
  if (items.length === 0) return null;
  return (
    <p className="flex flex-wrap gap-x-4 gap-y-1.5 pt-3 border-t border-slate-100 text-sm text-slate-500">
      {items.map((t) => <Link key={t.key} to={t.to} className="hover:underline">{t.title} 0{t.unit}</Link>)}
    </p>
  );
}
