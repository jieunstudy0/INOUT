import { useEffect, useState } from 'react';
import { getAdminBoard, getAdminStatistics, getDashboardSummary } from '../../api/dashboardApi';
import { getStoreOrderPage } from '../../api/orderAdmApi';
import { getDeliveryList } from '../../api/deliveryApi';
import { getPendingChargeRequests } from '../../api/adminDepositApi';
import { getPendingSignups } from '../../api/adminUserApi';
import { getChangeRequestCounts } from '../../api/changeRequestApi';
import { getLowStockAlerts } from '../../api/stockApi';
import DashboardShell from '../../components/dashboard/DashboardShell';
import DashboardPanel, { Row, RowButton, Tag } from '../../components/dashboard/DashboardPanel';
import MonthChart from '../../components/dashboard/MonthChart';
import TaskPanel from '../../components/dashboard/TaskPanel';
import { task } from '../../utils/dashboardTask';
import { daysLeft, formatDue } from '../../utils/dueDate';
import { waitedFor, withUnit } from '../../utils/format';
import { useParts } from '../../utils/useParts';

const REFRESH_MS = 5 * 60 * 1000;

const LOADERS = {
  summary: getDashboardSummary,
  board: getAdminBoard,
  statistics: getAdminStatistics,
  orders: () => getStoreOrderPage({ statuses: ['ORDERED'], size: 1 }),
  ready: () => getDeliveryList({ status: 'READY', size: 1 }),
  charges: getPendingChargeRequests,
  signups: getPendingSignups,
  requests: getChangeRequestCounts,
  lowItems: getLowStockAlerts,
};

/** 매장 이름 앞의 '인아웃'은 모두 같으므로 좁은 칸에서는 뗀다 */
const shortStore = (name) => name.replace(/^인아웃 /, '');

/** 이 종류에서 가장 오래 기다린 건. 아직 못 받았으면 빈칸 */
const oldest = (w) => (w ? `가장 오래된 건 ${waitedFor(w.since)} · ${shortStore(w.storeName)}` : '');

function chargeSub(rows) {
  const stores = new Map();
  rows.forEach((r) => stores.set(r.storeName, (stores.get(r.storeName) ?? 0) + 1));
  const names = [...stores].slice(0, 3).map(([name, n]) => `${shortStore(name)} ${n}건`);
  return `${names.join(' · ')}${stores.size > 3 ? ` 외 ${stores.size - 3}곳` : ''}, 합계 ${withUnit(rows.reduce((sum, r) => sum + r.amount, 0), '원')}`;
}

function buildGroups({ summary, board, orders, ready, charges, signups, requests, lowItems }) {
  const openOf = (category) => requests.reduce((n, c) => n + (c.category === category ? c.open : 0), 0);
  return [
    {
      title: '발주 · 배송',
      tasks: [
        task({ key: 'order', title: '발주 승인 대기', unit: '건', to: '/admin/orders?tab=ORDERED' }, orders,
          (page) => ({ count: page.totalElements, sub: oldest(board?.oldestOrder) })),
        task({ key: 'partial', title: '품목이 남은 발주', unit: '건', to: '/admin/orders?tab=PARTIAL' }, summary,
          (s) => ({ count: s.undecidedOrderCount, sub: '일부 품목만 정한 부분 처리' })),
        task({ key: 'ready', title: '출고 대기 배송', unit: '건', to: '/admin/delivery?status=READY' }, ready,
          (page) => ({ count: page.totalElements, sub: oldest(board?.oldestDelivery) })),
        task({ key: 'low', title: '본사 재고 부족', unit: '품목', to: '/admin/stock' }, lowItems, (items) => {
          const out = items.filter((i) => !i.currentStock).length;
          return { count: items.length, sub: `품절 ${out} · 부족 ${items.length - out}` };
        }),
        task({ key: 'ai', title: 'AI 입고 초안', unit: '품목', to: '/admin/inbound?kind=ai' }, summary,
          (s) => ({ count: s.aiSuggestedPendingOrderCount, sub: '보낼지 정하지 않은 제안' })),
      ],
    },
    {
      title: '매장 지원',
      tasks: [
        task({ key: 'issue', title: '배송 이상 신고', unit: '건', to: '/admin/requests?category=DELIVERY_ISSUE' }, requests,
          () => ({ count: openOf('DELIVERY_ISSUE'), sub: oldest(board?.oldestIssue), urgent: true })),
        task({ key: 'info', title: '상품 정보 오류', unit: '건', to: '/admin/requests' }, requests,
          () => ({ count: openOf('ITEM_INFO'), sub: '매장이 알려 온 틀린 정보' })),
        task({ key: 'inquiry', title: '답변 대기 문의', unit: '건', to: '/admin/inquiries' }, summary,
          (s) => ({ count: s.waitingInquiryCount, sub: `AI 초안이 있는 문의 ${s.aiDraftInquiryCount}` })),
      ],
    },
    {
      title: '예치금 · 인사',
      tasks: [
        task({ key: 'charge', title: '충전 승인 대기', unit: '건', to: '/admin/deposit/charges' }, charges,
          (rows) => ({ count: rows.length, sub: rows.length > 0 && chargeSub(rows) })),
        task({ key: 'signup', title: '가입 승인', unit: '명', to: '/admin/signups' }, signups,
          (rows) => ({ count: rows.length, sub: '역할·매장을 정해 승인' })),
      ],
    },
  ];
}

const STAGE = {
  APPROVAL: { label: '아직 승인 전', to: (id) => `/admin/orders/${id}` },
  READY: { label: '아직 출고 전', to: (id) => `/admin/delivery/${id}` },
  SHIPPING: { label: '배송 중', to: (id) => `/admin/delivery/${id}` },
};

function DueTag({ dueDate }) {
  const left = daysLeft(dueDate);
  if (left < 0) return <Tag tone="red">{-left}일 지남</Tag>;
  return <Tag tone="orange">{['오늘까지', '내일까지'][left] ?? `${left}일 남음`}</Tag>;
}

function DuePanel({ board }) {
  const orders = board?.dueOrders ?? [];
  return (
    <DashboardPanel title="배송 기한이 가깝거나 지난 발주" part={board} note="매장이 요청한 기한">
      {orders.length === 0 && <p className="py-5 text-sm text-center text-slate-500">이틀 안에 기한이 오거나 지난 발주가 없습니다.</p>}
      <ul>
        {orders.map((o) => (
          <Row key={o.orderId} to={STAGE[o.stage].to(o.orderId)} tag={<DueTag dueDate={o.dueDate} />}
            title={`#${o.orderId} ${o.storeName}`} sub={`기한 ${formatDue(o.dueDate)} · ${STAGE[o.stage].label}`} right={<RowButton>보기</RowButton>} />
        ))}
      </ul>
      {board?.dueOrderCount > orders.length && (
        <p className="pt-3 border-t border-slate-100 text-sm text-slate-500">이 밖에 {board.dueOrderCount - orders.length}건이 더 있습니다. 급한 것부터 처리하면 다음 건이 나옵니다.</p>
      )}
    </DashboardPanel>
  );
}

/** 이름과 막대. rows: [{ name, value, unit }] 큰 것부터 */
function RankChart({ rows }) {
  if (rows.length === 0) return <p className="py-6 text-sm text-center text-slate-500">아직 기록이 없습니다.</p>;
  return (
    <ul className="space-y-3 pt-1">
      {rows.map((r, i) => (
        <li key={i} className="text-sm">
          <span className="flex justify-between gap-3">
            <span className="truncate text-slate-700">{r.name}</span>
            <span className="shrink-0 tabular-nums text-slate-900">{withUnit(r.value, r.unit)}</span>
          </span>
          <span className="block mt-1 h-2 rounded-r bg-indigo-500" style={{ width: `${(r.value / rows[0].value) * 100}%` }} />
        </li>
      ))}
    </ul>
  );
}

export default function AdminDashboard() {
  const { parts, reload } = useParts(LOADERS);
  const { summary, board, statistics } = parts;
  const [updatedAt, setUpdatedAt] = useState(() => new Date());

  const refresh = () => reload().then(() => setUpdatedAt(new Date()));

  useEffect(() => {
    const timer = setInterval(() => reload().then(() => setUpdatedAt(new Date())), REFRESH_MS);
    return () => clearInterval(timer);
  }, [reload]);

  const today = summary ? `오늘 들어온 발주 ${withUnit(summary.todayNewOrderCount, '건')}, ${withUnit(summary.todayOrderAmount, '원')} · ` : '';

  return (
    <DashboardShell title="본사 업무" onRefresh={refresh}
      subtitle={`${today}${updatedAt.toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit' })} 기준 (5분마다 새로 불러옵니다)`}>
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-4 items-start">
        {buildGroups(parts).map((g) => <TaskPanel key={g.title} {...g} />)}
      </div>
      <DuePanel board={board} />
      <div className="grid grid-cols-1 lg:grid-cols-3 gap-4 items-start">
        <DashboardPanel title="월별 발주 금액" note="만원" part={statistics}>
          {statistics && <MonthChart months={statistics.monthlyTrends} />}
        </DashboardPanel>
        <DashboardPanel title="발주가 많은 매장" note="최근 한 달" part={statistics}>
          {statistics && <RankChart rows={statistics.storeFrequencies.map((s) => ({ name: s.storeName, value: s.orderCount, unit: '건' }))} />}
        </DashboardPanel>
        <DashboardPanel title="많이 나간 상품" note="최근 한 달" part={statistics}>
          {statistics && <RankChart rows={statistics.topConsumedItems.map((i) => ({ name: i.itemName, value: i.totalConsumed, unit: i.unit || '개' }))} />}
        </DashboardPanel>
      </div>
    </DashboardShell>
  );
}
