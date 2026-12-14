import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { cancelRequestTarget, getRequestTask, resolveRequest } from '../../api/changeRequestApi';
import { confirmDialog } from '../../utils/dialog';
import { DEFAULT_ITEM_IMAGE } from '../../utils/images';
import { isStaleDataError } from '../../utils/resultCodes';
import { Toast } from '../../utils/toast';
import AuthImage from '../common/AuthImage';
import Spinner from '../common/Spinner';
import QtyInput from './QtyInput';

const MAX_QTY = 99999;
const field = 'block w-full px-3 py-2.5 text-sm border border-slate-300 rounded-lg bg-white focus:outline-none focus:border-indigo-600 disabled:bg-slate-50';
const primary = 'w-full py-3 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50';
const dangerBtn = 'w-full py-2.5 text-sm font-semibold rounded-lg border border-rose-300 text-rose-700 hover:bg-rose-50 disabled:opacity-50';
const won = (v) => `${Number(v || 0).toLocaleString('ko-KR')}원`;
const isQty = (v) => v !== '' && Number.isInteger(Number(v)) && Number(v) >= 0 && Number(v) <= MAX_QTY;

/** 종류별 제목과 안내. 종류를 더하면 utils/changeRequest.js의 hasOwnerTask도 고친다 */
const TASKS = {
  STOCK_CORRECTION: { title: '매장 재고 고치기', pick: '어느 재고인가요?', none: '매장 재고에 등록된 상품이 없습니다.' },
  ORDER_CHANGE: { title: '발주 수정 · 취소', pick: '어느 발주인가요?', none: '이 직원이 올린 발주 중 고칠 수 있는 것이 없습니다. 본사가 처리한 발주는 고칠 수 없습니다.' },
  LEAVE_CHANGE: { title: '연차 변경 · 취소', pick: '어느 연차인가요?', none: '이 직원의 연차 중 바꿀 수 있는 것이 없습니다.' },
  PROFILE_CHANGE: { title: '직원 정보 고치기' },
};

/**
 * 점주가 받은 요청을 그 자리에서 고치는 칸. 고치면 요청도 함께 완료된다.
 * 직원이 대상을 고르지 않고 보낸 요청이면 점주가 먼저 대상을 고른다.
 */
export default function OwnerTaskPanel({ request: r, onDone }) {
  const [task, setTask] = useState(null);
  const [failed, setFailed] = useState(false);
  const [targetId, setTargetId] = useState(null);
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const meta = TASKS[r.category];

  const load = useCallback((picked) => getRequestTask(r.requestId, picked)
    .then((data) => { setTask(data); setFailed(false); })
    .catch(() => setFailed(true)), [r.requestId]);
  useEffect(() => { load(); }, [load]);

  const pick = (id) => { setTargetId(id); load(id); };

  /** action: 서버에 보내는 일. 실패하면 적은 값은 그대로 두고, 그사이 바뀐 것이면 지금 값을 다시 보여 준다 */
  const run = async (action, done) => {
    setBusy(true);
    try {
      await action(targetId, message.trim() || null);
      Toast.success(`${done} 요청도 완료했습니다.`);
      onDone();
    } catch (err) {
      if (isStaleDataError(err)) { onDone(); load(targetId); }
    } finally {
      setBusy(false);
    }
  };

  const target = task && (task.stock || task.order || task.leave || task.profile);
  // 종류별 칸이 버튼 바로 위에 넣는다
  const answer = (
    <label className="block text-sm text-slate-700">
      직원에게 남길 답변 (선택)
      <input type="text" maxLength={255} value={message} onChange={(e) => setMessage(e.target.value)}
        placeholder="비우면 고친 내용이 답변으로 갑니다" className={`${field} mt-1`} />
    </label>
  );
  const props = { request: r, busy, run, answer };
  return (
    <section className="rounded-2xl border-2 border-indigo-600 bg-white p-5 space-y-4">
      <div>
        <h3 className="text-base font-bold text-slate-900">{meta.title}</h3>
        <p className="mt-1 text-sm text-slate-600 break-keep">여기서 고치면 바로 반영되고, 이 요청도 완료됩니다.</p>
      </div>

      {failed && <button type="button" onClick={() => load(targetId)} className="text-sm font-semibold text-indigo-700 underline underline-offset-4">불러오지 못했습니다. 다시 시도</button>}
      {!failed && !task && <div className="py-6 flex justify-center"><Spinner /></div>}

      {task?.options.length > 0 && (
        <label className="block text-sm font-semibold text-slate-700">
          {meta.pick}
          <select value={targetId || ''} onChange={(e) => pick(Number(e.target.value) || null)} className={`${field} mt-1 font-normal`}>
            <option value="">골라 주세요</option>
            {task.options.map((o) => <option key={o.id} value={o.id}>{o.name} · {o.detail}</option>)}
          </select>
        </label>
      )}
      {task && !target && task.options.length === 0 && <p className="text-sm text-slate-600 break-keep">{meta.none} 아래에서 답변을 남기거나 반려해 주세요.</p>}

      {target && (
        <>
          {task.stock && <StockTask key={task.stock.id} stock={task.stock} {...props} />}
          {task.order && <OrderTask key={`${task.order.id}-${task.order.totalPrice}`} order={task.order} {...props} />}
          {task.leave && <LeaveTask key={`${task.leave.id}-${task.leave.status}`} leave={task.leave} {...props} />}
          {task.profile && <ProfileTask profile={task.profile} {...props} />}
        </>
      )}
    </section>
  );
}

function ItemHead({ imageUrl, name, sub }) {
  return (
    <div className="flex items-center gap-3 min-w-0">
      <AuthImage src={imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt="" loading="lazy"
        className="shrink-0 w-12 h-12 rounded-[10px] object-cover bg-slate-50 border border-slate-200" />
      <span className="min-w-0">
        <span className="block text-sm font-semibold text-slate-800 break-keep">{name}</span>
        <span className="block text-xs text-slate-500">{sub}</span>
      </span>
    </div>
  );
}

function StockTask({ request: r, stock, busy, run, answer }) {
  const [qty, setQty] = useState(String(stock.quantity));
  const diff = Number(qty) - stock.quantity;

  const submit = async () => {
    if (!isQty(qty)) { Toast.warning('실제 수량은 0 ~ 99,999개로 입력해 주세요.'); return; }
    const ok = await confirmDialog(diff === 0 ? '기록과 실제 수량이 같습니다. 바꾸지 않고 요청을 완료할까요?' : '매장 재고를 고칠까요?', {
      title: '매장 재고 정정',
      details: [
        { label: '상품', value: stock.itemName },
        { label: '기록', value: `${stock.quantity.toLocaleString()}개` },
        { label: '실제', value: `${Number(qty).toLocaleString()}개 (${diff > 0 ? '+' : ''}${diff.toLocaleString()})`, strong: true },
      ],
      notes: ['재고 기록에 [조정]으로 남습니다.'],
      confirmLabel: diff === 0 ? '요청 완료' : '고치고 완료',
      danger: false,
    });
    if (ok) run((targetId, message) => resolveRequest(r.requestId, 'stock', { targetId, actualQuantity: Number(qty), message }), diff === 0 ? '재고는 그대로 두었습니다.' : '매장 재고를 고쳤습니다.');
  };

  return (
    <div className="space-y-3">
      <ItemHead imageUrl={stock.imageUrl} name={stock.itemName} sub={`지금 기록 ${stock.quantity.toLocaleString()}개`} />
      <div className="flex items-center justify-between gap-3">
        <span className="text-sm font-semibold text-slate-700">실제 수량</span>
        <QtyInput value={qty} max={MAX_QTY} label="실제 수량" onChange={setQty} />
      </div>
      <p className="text-sm text-slate-600 tabular-nums">차이 <b className="text-slate-900">{isQty(qty) ? `${diff > 0 ? '+' : ''}${diff.toLocaleString()}개` : '-'}</b></p>
      {answer}
      <button type="button" disabled={busy} onClick={submit} className={primary}>{busy ? '처리 중...' : '이 수량으로 고치고 완료'}</button>
    </div>
  );
}

function OrderTask({ request: r, order, busy, run, answer }) {
  const [qty, setQty] = useState(() => Object.fromEntries(order.lines.map((l) => [l.orderDetailId, String(l.quantity)])));
  const valid = order.lines.every((l) => isQty(qty[l.orderDetailId]));
  const total = order.lines.reduce((sum, l) => sum + l.unitPrice * (Number(qty[l.orderDetailId]) || 0), 0);
  const diff = total - order.lines.reduce((sum, l) => sum + l.unitPrice * l.quantity, 0);
  const changed = order.lines.filter((l) => Number(qty[l.orderDetailId]) !== l.quantity);
  const orderLink = <Link to={`/owner/orders/${order.id}`} className="font-bold underline underline-offset-4">발주 #{order.id}</Link>;

  if (!order.changeable) {
    return <p className="text-sm text-slate-700 break-keep">{orderLink} — 본사가 이미 처리했거나 끝난 발주라 여기서 고치거나 취소할 수 없습니다. 아래에서 답변을 남기거나 반려해 주세요.</p>;
  }

  const moneyRow = !order.paid ? { label: '예치금', value: '결제 전이라 바뀌지 않음' }
    : diff === 0 ? { label: '예치금', value: '바뀌지 않음' }
      : { label: diff > 0 ? '예치금에서 더 결제' : '예치금으로 환불', value: won(Math.abs(diff)), strong: true };

  const save = async () => {
    if (!valid) { Toast.warning('수량은 0 ~ 99,999개로 입력해 주세요.'); return; }
    if (changed.length === 0) { Toast.warning('수량을 바꾼 품목이 없습니다.'); return; }
    if (total === 0) { Toast.warning('모든 품목을 빼려면 [발주 취소]를 눌러 주세요.'); return; }
    const ok = await confirmDialog('발주 수량을 고칠까요?', {
      title: '발주 수정',
      subtitle: `발주 #${order.id}`,
      details: [
        ...changed.map((l) => ({ label: l.itemName, value: Number(qty[l.orderDetailId]) === 0 ? `${l.quantity}개 → 뺌` : `${l.quantity}개 → ${Number(qty[l.orderDetailId])}개` })),
        { label: '바뀐 발주 금액', value: won(total) },
        moneyRow,
      ],
      notes: [order.paid ? '본사 승인 대기 상태는 그대로입니다.' : '직원 기안 상태는 그대로입니다. 결제와 본사 승인 요청은 발주 상세에서 해 주세요.'],
      confirmLabel: '고치고 완료',
      danger: false,
    });
    if (ok) run((targetId, message) => resolveRequest(r.requestId, 'order', { targetId, message, lines: order.lines.map((l) => ({ orderDetailId: l.orderDetailId, quantity: Number(qty[l.orderDetailId]) })) }), '발주 수량을 고쳤습니다.');
  };

  const cancel = async () => {
    const ok = await confirmDialog('이 발주를 취소할까요?', {
      title: '발주 취소',
      subtitle: `발주 #${order.id}`,
      details: [
        { label: '품목', value: `${order.lines[0].itemName}${order.lines.length > 1 ? ` 외 ${order.lines.length - 1}개` : ''}` },
        order.paid ? { label: '예치금으로 환불', value: won(order.totalPrice), strong: true } : { label: '예치금', value: '결제 전이라 환불할 금액 없음' },
      ],
      notes: ['취소한 발주는 되돌릴 수 없습니다. 필요하면 새로 발주해야 합니다.'],
      confirmLabel: '발주 취소',
      cancelLabel: '닫기',
      danger: true,
    });
    if (ok) run((targetId, message) => cancelRequestTarget(r.requestId, 'order', { targetId, message }), '발주를 취소했습니다.');
  };

  return (
    <div className="space-y-3">
      <p className="text-sm text-slate-700">{orderLink} · {order.paid ? '결제함, 본사 승인 대기' : '점주 결제 전'}</p>
      <ul className="border-y border-slate-200 divide-y divide-slate-100">
        {order.lines.map((l) => (
          <li key={l.orderDetailId} className="py-3 space-y-2">
            <ItemHead imageUrl={l.imageUrl} name={l.itemName} sub={`${won(l.unitPrice)} · 지금 ${l.quantity}개`} />
            <div className="flex justify-end"><QtyInput value={qty[l.orderDetailId]} max={MAX_QTY} label={`${l.itemName} 수량`} onChange={(v) => setQty((q) => ({ ...q, [l.orderDetailId]: v }))} /></div>
          </li>
        ))}
      </ul>
      <p className="text-xs text-slate-500">0개로 바꾸면 그 품목을 뺍니다.</p>
      <dl className="text-sm text-slate-700 space-y-1 tabular-nums">
        <div className="flex justify-between"><dt>바뀐 발주 금액</dt><dd className="font-semibold text-slate-900">{won(total)}</dd></div>
        <div className="flex justify-between gap-3"><dt>{moneyRow.label}</dt><dd className="font-semibold text-slate-900 text-right">{moneyRow.value}</dd></div>
      </dl>
      {answer}
      <button type="button" disabled={busy} onClick={save} className={primary}>{busy ? '처리 중...' : '이대로 고치고 완료'}</button>
      <button type="button" disabled={busy} onClick={cancel} className={dangerBtn}>발주 취소하고 완료</button>
    </div>
  );
}

const LEAVE_TYPES = { ANNUAL: '연차', HALF_DAY: '반차', SICK: '병가' };
const LEAVE_STATUS = { PENDING: '승인 대기', APPROVED: '승인함', HOLD: '보류 중', REJECTED: '반려함', CANCELLED: '취소함' };
const periodText = (start, end) => (start === end ? start : `${start} ~ ${end}`);

function LeaveTask({ request: r, leave, busy, run, answer }) {
  const [form, setForm] = useState({ startDate: leave.startDate, endDate: leave.endDate, type: leave.type });
  const half = form.type === 'HALF_DAY';
  const endDate = half ? form.startDate : form.endDate;
  const now = `${periodText(leave.startDate, leave.endDate)} · ${LEAVE_TYPES[leave.type]}`;

  if (!leave.changeable) {
    return <p className="text-sm text-slate-700 break-keep">{now} — 이미 반려했거나 취소한 연차라 바꿀 수 없습니다. 아래에서 답변을 남기거나 반려해 주세요.</p>;
  }

  const save = async () => {
    if (!form.startDate || !endDate) { Toast.warning('시작일과 종료일을 골라 주세요.'); return; }
    if (form.startDate > endDate) { Toast.warning('종료일은 시작일보다 빠를 수 없습니다.'); return; }
    if (form.startDate === leave.startDate && endDate === leave.endDate && form.type === leave.type) { Toast.warning('바꾼 날짜나 종류가 없습니다.'); return; }
    const ok = await confirmDialog('연차를 바꿀까요?', {
      title: '연차 변경',
      subtitle: r.requesterName,
      details: [{ label: '지금', value: now }, { label: '바꾼 뒤', value: `${periodText(form.startDate, endDate)} · ${LEAVE_TYPES[form.type]}`, strong: true }],
      notes: [leave.status === 'APPROVED' ? '승인된 상태 그대로 날짜가 바뀝니다.' : '바꾸면서 바로 승인됩니다.'],
      confirmLabel: '바꾸고 완료',
      danger: false,
    });
    if (ok) run((targetId, message) => resolveRequest(r.requestId, 'leave', { targetId, message, ...form, endDate }), '연차를 바꿨습니다.');
  };

  const cancel = async () => {
    const ok = await confirmDialog('이 연차를 취소할까요?', {
      title: '연차 취소',
      subtitle: r.requesterName,
      details: [{ label: '연차', value: now }, { label: '상태', value: LEAVE_STATUS[leave.status] }],
      notes: [leave.status === 'APPROVED' ? '쓴 것으로 센 날짜가 남은 연차로 돌아옵니다.' : '승인하지 않은 신청이라 남은 연차는 그대로입니다.', '취소한 연차는 되돌릴 수 없습니다.'],
      confirmLabel: '연차 취소',
      cancelLabel: '닫기',
      danger: true,
    });
    if (ok) run((targetId, message) => cancelRequestTarget(r.requestId, 'leave', { targetId, message }), '연차를 취소했습니다.');
  };

  return (
    <div className="space-y-3">
      <div className="text-sm text-slate-700">
        <p>지금 <b className="text-slate-900">{now}</b> ({LEAVE_STATUS[leave.status]})</p>
        {leave.reason && <p className="mt-0.5 text-slate-500 break-words">신청 사유: {leave.reason}</p>}
      </div>
      <label className="block text-sm text-slate-700">종류
        <select value={form.type} onChange={(e) => setForm({ ...form, type: e.target.value })} className={`${field} mt-1`}>
          {Object.entries(LEAVE_TYPES).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>
      <label className="block text-sm text-slate-700">{half ? '날짜' : '시작일'}
        <input type="date" value={form.startDate} onChange={(e) => setForm({ ...form, startDate: e.target.value })} className={`${field} mt-1`} />
      </label>
      {!half && (
        <label className="block text-sm text-slate-700">종료일
          <input type="date" value={form.endDate} min={form.startDate || undefined} onChange={(e) => setForm({ ...form, endDate: e.target.value })} className={`${field} mt-1`} />
        </label>
      )}
      {answer}
      <button type="button" disabled={busy} onClick={save} className={primary}>{busy ? '처리 중...' : '이 날짜로 바꾸고 완료'}</button>
      <button type="button" disabled={busy} onClick={cancel} className={dangerBtn}>연차 취소하고 완료</button>
    </div>
  );
}

function ProfileTask({ request: r, profile, busy, run, answer }) {
  const [form, setForm] = useState({ name: profile.name || '', phone: profile.phone || '' });

  const save = async () => {
    const name = form.name.trim();
    const phone = form.phone.trim();
    if (!name || !phone) { Toast.warning('이름과 연락처를 모두 입력해 주세요.'); return; }
    const details = [
      name !== profile.name && { label: '이름', value: `${profile.name} → ${name}` },
      phone !== profile.phone && { label: '연락처', value: `${profile.phone || '없음'} → ${phone}` },
    ].filter(Boolean);
    if (details.length === 0) { Toast.warning('바꾼 내용이 없습니다.'); return; }
    const ok = await confirmDialog('직원 정보를 고칠까요?', { title: '직원 정보', subtitle: profile.name, details, confirmLabel: '고치고 완료', danger: false });
    if (ok) run((_, message) => resolveRequest(r.requestId, 'profile', { name, phone, message }), '직원 정보를 고쳤습니다.');
  };

  return (
    <div className="space-y-3">
      <label className="block text-sm text-slate-700">이름
        <input type="text" maxLength={50} value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} className={`${field} mt-1`} />
      </label>
      <label className="block text-sm text-slate-700">연락처
        <input type="tel" maxLength={20} value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} className={`${field} mt-1`} />
      </label>
      <p className="text-xs text-slate-500 break-keep">그 밖의 정보(입사일·사진·권한·한도)는 <Link to={`/owner/users/${profile.id}`} className="font-semibold underline underline-offset-4">직원 상세</Link>에서 고칩니다.</p>
      {answer}
      <button type="button" disabled={busy} onClick={save} className={primary}>{busy ? '처리 중...' : '이 정보로 고치고 완료'}</button>
    </div>
  );
}
