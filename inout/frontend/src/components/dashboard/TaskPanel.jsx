import DashboardPanel, { Row, ZeroLine } from './DashboardPanel';

/** 할 일을 종류별 건수로 보여 주는 카드. 0건인 종류는 아래 한 줄로 모은다 */
export default function TaskPanel({ title, tasks }) {
  const open = tasks.filter((t) => t.count !== 0);
  return (
    <DashboardPanel title={title} part={tasks.some((t) => t.loading) ? undefined : true}>
      {open.length === 0 && <p className="py-5 text-sm text-center text-slate-500">지금 할 일이 없습니다.</p>}
      <ul>
        {open.map((t) => (
          <Row key={t.key} to={t.to} title={t.title} sub={t.sub} right={(
            <span className={`shrink-0 text-lg font-semibold tabular-nums ${t.urgent ? 'text-amber-600' : 'text-slate-900'}`}>
              {t.count == null ? '-' : t.count.toLocaleString('ko-KR')}
              <span className="ml-0.5 text-xs font-normal text-slate-500">{t.unit}</span>
            </span>
          )} />
        ))}
      </ul>
      <ZeroLine items={tasks.filter((t) => t.count === 0)} />
    </DashboardPanel>
  );
}
