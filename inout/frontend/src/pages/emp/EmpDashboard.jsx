import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { getEmpDashboardSummary } from '../../api/dashboardEmpApi';
import { getPendingReceipts, getStoreStocks } from '../../api/storeStockApi';
import { getStockCountSheets } from '../../api/stockCountApi';
import { getStoreChangeRequestCounts } from '../../api/changeRequestApi';
import { getEmpStockDetail } from '../../api/stockEmpApi';
import { addToCart, getCart } from '../../api/cartEmpApi';
import DashboardShell from '../../components/dashboard/DashboardShell';
import DashboardPanel, { Row, Tag } from '../../components/dashboard/DashboardPanel';
import TaskPanel from '../../components/dashboard/TaskPanel';
import WorkStatusTable from '../../components/dashboard/WorkStatusTable';
import { task } from '../../utils/dashboardTask';
import ExpectedDateText from '../../components/delivery/ExpectedDateText';
import { useParts } from '../../utils/useParts';
import { shortDate, withOthers, withUnit } from '../../utils/format';
import { dispatchHeaderRefresh } from '../../utils/headerSync';
import { Toast } from '../../utils/toast';

const LOADERS = {
  summary: getEmpDashboardSummary,
  receipts: () => getPendingReceipts('emp'),
  sheets: getStockCountSheets,
  stocks: () => getStoreStocks('emp'),
  cart: getCart,
  requests: () => Promise.all(['TO_HQ', 'TO_OWNER'].map((view) => getStoreChangeRequestCounts({ view, mineOnly: true }))),
};

const MAX_LOW = 5;

/** 도착해서 수령 확인만 남은 배송 (보충 발송은 아직 오는 중이다) */
const hasArrived = (r) => r.deliveryStatus === 'COMPLETED' && !r.resend;
const itemsOf = (r) => withOthers(r.lines[0]?.itemName ?? '품목 없음', r.lines.length);
/** 끝나지 않은 요청 수 (단계별 건수에서 끝난 것을 뺀다) */
const openRequests = (counts) => counts.REQUESTED + counts.RECEIVED + counts.COUNTED;
/** 담을 수량: 안전재고까지 모자란 만큼에서 이미 도착했거나 오는 중인 것을 뺀다. 적어도 1 */
const qtyToAdd = (s, onTheWay) => Math.max(1, s.minStockLevel - s.quantity - onTheWay);
const sumOf = (lines, itemId, qty) => lines.filter((l) => l.itemId === itemId).reduce((n, l) => n + qty(l), 0);

function BigButton({ to, title, sub, primary }) {
  return (
    <Link to={to} className={`flex flex-col items-center justify-center min-h-24 px-2 py-4 rounded-2xl border text-center ${
      primary ? 'bg-indigo-600 border-indigo-600 text-white hover:bg-indigo-700' : 'bg-white border-slate-200 text-slate-900 hover:border-indigo-300'}`}>
      <span className="text-sm sm:text-base font-semibold">{title}</span>
      <span className={`mt-1 text-xs ${primary ? 'text-indigo-100' : 'text-slate-500'}`}>{sub}</span>
    </Link>
  );
}

/** 떨어져 가는 품목 한 줄. 이미 담았거나 오는 중이면 그렇다고 적어 두 번 주문하지 않게 한다 */
function LowStockRow({ stock, arrived, coming, inCart, onAdd }) {
  const [adding, setAdding] = useState(false);
  const unit = stock.unitDescription || '개';
  const qty = qtyToAdd(stock, arrived + coming);
  const add = async () => { setAdding(true); await onAdd(stock, qty); setAdding(false); };
  const notes = [
    `기준 ${stock.minStockLevel}${unit}`,
    arrived > 0 && `도착한 ${arrived}${unit} 수령 확인 전`,
    coming > 0 && `${coming}${unit} 오는 중`,
  ].filter(Boolean);
  return (
    <Row to={`/emp/stock-use/${stock.storeStockId}`} title={stock.itemName} sub={notes.join(' · ')}
      right={<Tag tone={stock.quantity === 0 ? 'red' : 'orange'}>{stock.quantity === 0 ? '없음' : `${stock.quantity}${unit} 남음`}</Tag>}
      action={inCart > 0 ? (
        <Link to="/emp/cart" className="shrink-0 px-3 py-2 rounded-lg text-sm whitespace-nowrap bg-slate-100 text-slate-600">{inCart}{unit} 담김</Link>
      ) : (
        <button type="button" onClick={add} disabled={adding} aria-label={`${stock.itemName} ${qty}${unit} 장바구니에 담기`}
          className="shrink-0 px-3 py-2 rounded-lg text-sm whitespace-nowrap border border-indigo-600 text-indigo-600 hover:bg-indigo-50 disabled:opacity-40">
          {adding ? '담는 중' : '담기'}
        </button>
      )} />
  );
}

export default function EmpDashboard() {
  const navigate = useNavigate();
  const { parts, reload } = useParts(LOADERS);
  const { summary, receipts, sheets, stocks, cart, requests } = parts;

  const arrived = receipts?.filter(hasArrived) ?? [];
  const coming = receipts?.filter((r) => !hasArrived(r)) ?? [];
  const arrivedLines = arrived.flatMap((r) => r.lines);
  const comingLines = coming.flatMap((r) => r.lines);
  // 안전재고에 견주어 많이 모자란 것부터
  const low = (stocks?.filter((s) => s.low) ?? []).sort((a, b) => a.quantity / (a.minStockLevel || 1) - b.quantity / (b.minStockLevel || 1));

  const tasks = [
    task({ key: 'receipt', title: '도착한 배송 수령 확인', unit: '건', to: '/emp/receipts' }, receipts, () => {
      const first = [...arrived].sort((a, b) => a.deliveredAt.localeCompare(b.deliveredAt))[0];
      return {
        count: arrived.length,
        sub: first && `#${first.orderId} ${itemsOf(first)} · ${shortDate(first.deliveredAt)} 도착`,
        ...(arrived.length === 1 && { to: `/emp/receipts/${first.orderId}` }),
      };
    }),
    task({ key: 'count', title: '재고 실사표 작성', unit: '장', to: '/emp/stock-counts' }, sheets, (rows) => {
      const open = rows.filter((s) => s.status === 'OPEN');
      return { count: open.length, sub: open.length > 0 && `${open[0].sheetCode} · ${open[0].lineCount}품목` };
    }),
    task({ key: 'request', title: '내 수정 요청', unit: '건', to: '/emp/requests?mine=1' }, requests, (counts) => {
      const [toHq, toOwner] = counts.map(openRequests);
      return {
        count: toHq + toOwner,
        sub: `본사로 ${toHq} · 점주에게 ${toOwner} · 답을 기다리는 중`,
        // 목록이 본사 / 점주로 나뉘어 있어, 본사로 보낸 것이 없으면 점주 쪽을 연다
        ...(toHq === 0 && toOwner > 0 && { to: '/emp/requests?tab=owner&mine=1' }),
      };
    }),
  ];

  /** 모자란 만큼 담는다. 본사에 그만큼 없으면 있는 만큼만 (본사 승인 때 반려되지 않도록) */
  const addLow = async (stock, wanted) => {
    const unit = stock.unitDescription || '개';
    try {
      const { currentStock } = await getEmpStockDetail(stock.itemId);
      if (!currentStock) {
        Toast.warning(`${stock.itemName}은(는) 본사에도 재고가 없어 지금은 담을 수 없습니다.`);
        return;
      }
      const qty = Math.min(wanted, currentStock);
      await addToCart(stock.itemId, qty);
      Toast.show(`${stock.itemName} ${qty}${unit}를 담았습니다. 수량은 장바구니에서 바꿀 수 있습니다.`, 'success', undefined,
        { label: '장바구니 보기', onClick: () => navigate('/emp/cart') });
      dispatchHeaderRefresh({ role: 'EMPLOYEE' });
      await reload();
    } catch {
      /* 오류 문구는 인터셉터가 보여 준다 */
    }
  };

  return (
    <DashboardShell
      title={summary ? `안녕하세요, ${summary.userName}님` : '오늘 업무'}
      subtitle={`${summary ? `${summary.storeName} · ` : ''}${new Date().toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'long' })}`}
      onRefresh={reload}>
      <div className="grid grid-cols-3 gap-2.5 sm:gap-4">
        <BigButton primary to="/emp/stock-use" title="재고 사용 기록" sub="쓴 만큼 바로" />
        <BigButton to="/emp/receipts" title="수령 확인" sub={receipts ? `도착 ${arrived.length}건` : '도착한 배송'} />
        <BigButton to="/emp/cart" title="장바구니" sub={cart ? `${cart.items.length}종 담김` : '담아 둔 상품'} />
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 items-start">
        <TaskPanel title="오늘 할 일" tasks={tasks} />
        <DashboardPanel title={stocks ? `떨어져 가는 품목 ${low.length}` : '떨어져 가는 품목'} part={stocks} link={{ to: '/emp/stock-use', label: '전체 재고' }}>
          {low.length === 0 && <p className="py-5 text-sm text-center text-slate-500">모자란 품목이 없습니다.</p>}
          <ul>
            {low.slice(0, MAX_LOW).map((s) => (
              <LowStockRow key={s.storeStockId} stock={s} onAdd={addLow}
                arrived={sumOf(arrivedLines, s.itemId, (l) => l.orderedQty)}
                coming={sumOf(comingLines, s.itemId, (l) => l.orderedQty)}
                inCart={sumOf(cart?.items ?? [], s.itemId, (l) => l.quantity)} />
            ))}
          </ul>
          {low.length > MAX_LOW && <p className="pt-3 border-t border-slate-100 text-sm text-slate-500">이 밖에 {low.length - MAX_LOW}품목이 더 있습니다.</p>}
        </DashboardPanel>
      </div>

      <DashboardPanel title="오는 배송" part={receipts} link={{ to: '/emp/deliveries', label: '배송 조회' }}>
        {coming.length === 0 && <p className="py-5 text-sm text-center text-slate-500">오고 있는 배송이 없습니다.</p>}
        <ul>
          {coming.map((r) => (
            <Row key={r.orderId} to={`/emp/deliveries/${r.orderId}`} title={`#${r.orderId} ${itemsOf(r)}`}
              sub={r.expectedDate ? <ExpectedDateText date={r.expectedDate} /> : `${shortDate(r.shippedAt)} ${r.resend ? '덜 온 수량을 다시 보냄' : '본사 출발'}`}
              right={<Tag>{r.resend ? '보충 발송' : '배송 중'}</Tag>} />
          ))}
        </ul>
      </DashboardPanel>

      <WorkStatusTable summary={summary} />

      <Link to="/emp/deposit" className="block px-4 py-3 rounded-xl bg-slate-50 text-sm text-slate-500 hover:underline">
        매장 예치금 <b className="text-slate-900">{withUnit(summary?.depositBalance, '원')}</b>
      </Link>
    </DashboardShell>
  );
}
