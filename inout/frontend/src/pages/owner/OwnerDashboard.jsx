import { useState } from 'react';
import { Link } from 'react-router-dom';
import { getOwnerDashboardSummary } from '../../api/dashboardOwnerApi';
import { getOwnerOrders } from '../../api/orderOwnerApi';
import { getVacationList } from '../../api/vacationOwnerApi';
import { getChangeRequestInbox } from '../../api/changeRequestApi';
import { getPendingReceipts, getStoreStocks } from '../../api/storeStockApi';
import { getOwnerStockCountSheets } from '../../api/stockCountApi';
import { getWorkersWithoutContract } from '../../api/contractApi';
import ChargeModal from '../../components/deposit/ChargeModal';
import { ForbiddenNotice } from '../../components/auth/RoleGuard';
import DashboardShell from '../../components/dashboard/DashboardShell';
import DashboardPanel, { Row, RowButton, Tag, ZeroLine } from '../../components/dashboard/DashboardPanel';
import { LOAD_FAILED } from '../../utils/dashboardTask';
import { shortDate, waitedFor, withOthers, withUnit } from '../../utils/format';
import { dispatchHeaderRefresh } from '../../utils/headerSync';
import { useParts } from '../../utils/useParts';

const MAX_ROWS = 8;
const MAX_LOW = 5;

const LOADERS = {
  summary: getOwnerDashboardSummary,
  drafts: () => getOwnerOrders({ status: 'REQUESTED', page: 0, size: 50 }),
  leaves: () => getVacationList({ status: 'PENDING', page: 0, size: 50 }),
  charges: () => getChangeRequestInbox({ openOnly: true, category: 'DEPOSIT_CHARGE' }),
  requests: () => getChangeRequestInbox({ openOnly: true, excludeCategory: 'DEPOSIT_CHARGE' }),
  receipts: () => getPendingReceipts('owner'),
  sheets: () => getOwnerStockCountSheets('SUBMITTED'),
  workers: getWorkersWithoutContract,
  stocks: () => getStoreStocks('owner'),
};

/** 쪽 나눔 목록: 첫 쪽에 다 들어오지 않으면 전체 건수를 따로 센다 */
const pageOf = (page) => ({ rows: page.content, total: page.totalElements });
const listOf = (rows) => ({ rows, total: rows.length });

/**
 * 할 일의 종류. part: LOADERS의 이름, pick: 받은 값 → { rows, total }, row: 한 건 → 화면의 한 줄
 * since가 오래된 줄이 먼저 온다. 결제할 기안(first)은 언제나 맨 위
 */
const KINDS = [
  {
    key: 'drafts', title: '결제할 기안', unit: '건', to: '/owner/orders?status=REQUESTED', tag: '기안', tone: 'navy', first: true, pick: pageOf,
    row: (o) => ({
      id: o.orderRequestId, since: o.requestDate, to: `/owner/orders/${o.orderRequestId}`, button: '검토 · 결제', primary: true,
      title: `${o.employeeName} · ${withOthers(o.representativeItemName, o.itemCount)}`, sub: `${withUnit(o.totalPrice, '원')} · ${waitedFor(o.requestDate)}`,
    }),
  },
  {
    key: 'leaves', title: '승인할 연차', unit: '건', to: '/owner/leaves', tag: '연차', tone: 'orange', pick: pageOf,
    row: (l) => ({
      id: l.leaveId, since: l.createdAt, to: '/owner/leaves', sub: waitedFor(l.createdAt),
      title: `${l.employeeName} · ${shortDate(l.startDate)}${l.endDate !== l.startDate ? ` ~ ${shortDate(l.endDate)}` : ''}`,
    }),
  },
  {
    // 본사에 충전을 신청해 둔 요청(처리 중)은 점주가 더 할 일이 없으므로 세지 않는다
    key: 'charges', title: '직원 충전 요청', unit: '건', to: '/owner/deposit/requests', tag: '충전', tone: 'teal',
    pick: (page) => listOf(page.content.filter((r) => r.status === 'REQUESTED')),
    row: (r) => ({ id: r.requestId, since: r.createdAt, to: '/owner/deposit/requests', title: `${r.requesterName} · ${r.content}`, sub: `${withUnit(r.amount, '원')} · ${waitedFor(r.createdAt)}` }),
  },
  {
    key: 'receipts', title: '수령 확인', unit: '건', to: '/owner/receipts', tag: '수령', tone: 'navy',
    pick: (rows) => listOf(rows.filter((r) => r.deliveryStatus === 'COMPLETED' && !r.resend)),
    row: (r) => ({
      id: r.orderId, since: r.deliveredAt, to: `/owner/receipts/${r.orderId}`, button: '확인',
      title: `#${r.orderId} ${withOthers(r.lines[0]?.itemName ?? '품목 없음', r.lines.length)}`, sub: `${shortDate(r.deliveredAt)} 도착 · 수령 확인 전`,
    }),
  },
  {
    key: 'sheets', title: '실사 승인', unit: '장', to: '/owner/stock-counts', tag: '실사', tone: 'orange', pick: listOf,
    row: (s) => ({ id: s.sheetId, since: s.submittedAt, to: '/owner/stock-counts', title: `${s.submittedByName} 제출 · ${s.lineCount}품목 중 차이 ${s.mismatchCount}`, sub: waitedFor(s.submittedAt) }),
  },
  {
    key: 'requests', title: '받은 수정 요청', unit: '건', to: '/owner/requests', tag: '요청', tone: 'navy', pick: pageOf,
    row: (r) => ({ id: r.requestId, since: r.createdAt, to: `/owner/requests/${r.requestId}`, title: `${r.requesterName} · ${r.title}`, sub: `${r.categoryLabel} · ${waitedFor(r.createdAt)}` }),
  },
  {
    // 언제부터였는지 기록이 없어 맨 아래에 한 줄로 묶는다
    key: 'workers', title: '계약서를 안 쓴 직원', unit: '명', to: '/owner/contracts', tag: '계약', tone: 'red',
    pick: (workers) => ({ rows: workers.length > 0 ? [workers] : [], total: workers.length }),
    row: (workers) => ({ id: 'all', since: '9999', to: '/owner/contracts', title: `계약서를 안 쓴 직원 ${workers.length}명`, sub: workers.map((w) => w.name).join(', ') }),
  },
];

/** 종류마다 받은 목록을 한 줄씩 펼쳐 하나의 할 일 목록으로 만든다 */
function buildTodo(parts) {
  const picked = KINDS.map((kind) => ({ kind, ...(parts[kind.key] ? kind.pick(parts[kind.key]) : { rows: [], total: null }) }));
  const rows = picked.flatMap(({ kind, rows: list }) => list.map((v) => ({ kind, ...kind.row(v) })))
    .sort((a, b) => Number(!!b.kind.first) - Number(!!a.kind.first) || a.since.localeCompare(b.since));
  return {
    rows,
    total: picked.reduce((n, p) => n + (p.total ?? 0), 0),
    /** 목록을 다 받지 못한 종류 */
    cut: picked.filter((p) => p.kind.key !== 'workers' && p.total > p.rows.length).map((p) => ({ ...p.kind, left: p.total - p.rows.length })),
    zero: picked.filter((p) => p.total === 0).map((p) => p.kind),
    failed: KINDS.filter((k) => parts[k.key] === null),
    loading: KINDS.some((k) => parts[k.key] === undefined),
  };
}

function TodoPanel({ todo }) {
  const [all, setAll] = useState(false);
  const shown = all ? todo.rows : todo.rows.slice(0, MAX_ROWS);
  return (
    <DashboardPanel title="결제 · 승인할 일" note="기안 먼저, 그다음 오래 기다린 순" part={todo.loading ? undefined : true}>
      {todo.rows.length === 0 && todo.failed.length === 0 && <p className="py-6 text-sm text-center text-slate-500">지금 처리할 일이 없습니다.</p>}
      <ul>
        {shown.map(({ kind, id, to, title, sub, button = '보기', primary }) => (
          <Row key={`${kind.key}-${id}`} to={to} title={title} sub={sub} tag={<Tag tone={kind.tone}>{kind.tag}</Tag>}
            right={<RowButton primary={primary}>{button}</RowButton>} />
        ))}
      </ul>
      {todo.rows.length > MAX_ROWS && (
        <button type="button" onClick={() => setAll(!all)} className="w-full py-3 border-t border-slate-100 text-sm text-indigo-500 hover:underline">
          {all ? '접기' : `${todo.rows.length - MAX_ROWS}줄 더 보기`}
        </button>
      )}
      {todo.cut.map((k) => (
        <p key={k.key} className="pt-2 text-sm text-slate-500">
          <Link to={k.to} className="hover:underline">{k.title} {k.left}{k.unit}이 더 있습니다. 전체 목록 보기</Link>
        </p>
      ))}
      {todo.failed.length > 0 && <p className="py-2 text-sm text-rose-600">{todo.failed.map((k) => k.title).join(', ')}: {LOAD_FAILED}</p>}
      <ZeroLine items={todo.zero} />
    </DashboardPanel>
  );
}

function DepositPanel({ summary, onCharge }) {
  const left = summary ? summary.depositBalance - summary.draftAmount : 0;
  return (
    <DashboardPanel title="매장 예치금" part={summary} link={{ to: '/owner/deposit', label: '사용 내역' }}>
      {summary && (
        <dl className="text-sm tabular-nums [&>div]:flex [&>div]:justify-between [&>div]:gap-3 [&>div]:py-1.5 [&_dt]:text-slate-500">
          <div><dt>지금 잔액</dt><dd className={summary.draftCount ? '' : 'text-lg font-semibold text-slate-900'}>{withUnit(summary.depositBalance, '원')}</dd></div>
          {summary.draftCount > 0 && (
            <>
              <div><dt>결제할 기안 {summary.draftCount}건</dt><dd>− {withUnit(summary.draftAmount, '원')}</dd></div>
              <div className="mt-1.5 pt-3! border-t border-slate-200 text-base font-semibold">
                <dt>{left < 0 ? '모두 결제하려면 모자란 금액' : '모두 결제하면'}</dt>
                <dd className={left < 0 ? 'text-rose-600' : 'text-slate-900'}>{withUnit(Math.abs(left), '원')}</dd>
              </div>
            </>
          )}
        </dl>
      )}
      <button type="button" onClick={onCharge}
        className={`mt-3 w-full py-2.5 text-sm rounded-xl border border-indigo-600 ${left < 0 ? 'bg-indigo-600 text-white hover:bg-indigo-700' : 'text-indigo-600 hover:bg-indigo-50'}`}>
        충전하기
      </button>
    </DashboardPanel>
  );
}

/** 배송이 지금 어디까지 왔는지 */
const STAGES = [
  { label: '본사 승인 대기', field: 'pendingOrderCount', to: '/owner/orders?status=ORDERED' },
  { label: '배송 준비', field: 'readyDeliveryCount', to: '/owner/deliveries?status=READY' },
  { label: '배송 중', field: 'shippingDeliveryCount', to: '/owner/deliveries?status=SHIPPING' },
  { label: '오늘 도착', field: 'arrivedTodayCount', to: '/owner/deliveries?status=COMPLETED' },
];

export default function OwnerDashboard() {
  const [chargeOpen, setChargeOpen] = useState(false);
  const { parts, reload } = useParts(LOADERS);
  const { summary, stocks } = parts;
  const todo = buildTodo(parts);
  const low = (stocks?.filter((s) => s.low) ?? []).sort((a, b) => a.quantity / (a.minStockLevel || 1) - b.quantity / (b.minStockLevel || 1));

  let subtitle = '처리할 일을 불러오는 중입니다';
  if (!todo.loading) subtitle = todo.total > 0 ? `처리할 일이 ${todo.total}건 있습니다` : '처리할 일이 없습니다';
  if (summary) subtitle = `${summary.ownerName} 점주님, ${subtitle}`;

  return (
    <>
      <ForbiddenNotice />
      <DashboardShell title={summary?.storeName ?? '매장 대시보드'} subtitle={subtitle} onRefresh={reload}>
        <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1.75fr)_minmax(0,1fr)] gap-4 items-start">
          <TodoPanel todo={todo} />
          <div className="space-y-4">
            <DepositPanel summary={summary} onCharge={() => setChargeOpen(true)} />
            <DashboardPanel title="이번 달 발주" part={summary} note="본사로 보낸 금액">
              {summary && (
                <>
                  <p className="text-lg font-semibold tabular-nums text-slate-900">{withUnit(summary.monthOrderAmount, '원')}</p>
                  <p className="mt-0.5 text-sm tabular-nums text-slate-500">지난달 {withUnit(summary.lastMonthOrderAmount, '원')}</p>
                </>
              )}
            </DashboardPanel>
          </div>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 items-start">
          <DashboardPanel title="발주 · 배송 상태" part={summary} link={{ to: '/owner/orders', label: '발주 조회' }}>
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5">
              {summary && STAGES.map((s) => (
                <Link key={s.field} to={s.to} className="px-2 py-3 rounded-xl bg-slate-50 hover:bg-slate-100 text-center">
                  <span className="block text-xl font-semibold tabular-nums text-slate-900">{withUnit(summary[s.field])}</span>
                  <span className="text-xs text-slate-600">{s.label}</span>
                </Link>
              ))}
            </div>
          </DashboardPanel>
          <DashboardPanel title={stocks ? `떨어져 가는 품목 ${low.length}` : '떨어져 가는 품목'} part={stocks} link={{ to: '/owner/store-stocks', label: '매장 재고' }}>
            {low.length === 0 && <p className="py-5 text-sm text-center text-slate-500">모자란 품목이 없습니다.</p>}
            <ul>
              {low.slice(0, MAX_LOW).map((s) => (
                <Row key={s.storeStockId} to={`/owner/store-stocks/${s.storeStockId}`} title={s.itemName}
                  right={<Tag tone={s.quantity === 0 ? 'red' : 'orange'}>{s.quantity === 0 ? '없음' : s.quantity} / 기준 {s.minStockLevel}{s.unitDescription || '개'}</Tag>} />
              ))}
            </ul>
            {low.length > MAX_LOW && <p className="pt-3 border-t border-slate-100 text-sm text-slate-500">이 밖에 {low.length - MAX_LOW}품목이 더 있습니다.</p>}
          </DashboardPanel>
        </div>
      </DashboardShell>
      <ChargeModal
        key={chargeOpen ? 'open' : 'closed'}
        open={chargeOpen}
        balance={summary?.depositBalance ?? 0}
        onClose={() => setChargeOpen(false)}
        onSuccess={() => {
          reload();
          dispatchHeaderRefresh({ role: 'OWNER' });
        }}
      />
    </>
  );
}
