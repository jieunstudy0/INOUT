import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { getReceipt, receiveDelivery } from '../api/storeStockApi';
import AuthImage from '../components/common/AuthImage';
import AutoGrowTextarea from '../components/common/AutoGrowTextarea';
import BackButton from '../components/common/BackButton';
import EmptyState from '../components/common/EmptyState';
import InfoTable from '../components/common/InfoTable';
import ExpectedDateText from '../components/delivery/ExpectedDateText';
import PersonName from '../components/common/PersonName';
import Spinner from '../components/common/Spinner';
import QtyInput from '../components/request/QtyInput';
import WrongItemPicker from '../components/request/WrongItemPicker';
import { confirmDialog } from '../utils/dialog';
import { DEFAULT_ITEM_IMAGE } from '../utils/images';
import { isStaleDataError } from '../utils/resultCodes';
import { formatDateTime } from '../utils/stockCount';
import { Toast } from '../utils/toast';

const card = 'rounded-2xl border border-slate-200 bg-white';
const whole = (v) => v !== '' && Number.isInteger(Number(v)) && Number(v) >= 0;

/** 처음 채울 수량: 모두 정상. 수령 확인 전에 먼저 보낸 신고가 있으면 그 수량만큼 뺀다 */
function initialRows(receipt, reports) {
  return Object.fromEntries(receipt.lines.map((l) => {
    const sum = (types) => reports.filter((r) => types.includes(r.issueType))
      .flatMap((r) => r.items).filter((i) => i.orderDetailId === l.orderDetailId).reduce((n, i) => n + i.quantity, 0);
    const damaged = Math.min(l.orderedQty, sum(['DAMAGED']));
    const missing = Math.min(l.orderedQty - damaged, sum(['SHORTAGE', 'WRONG_ITEM']));
    return [l.orderDetailId, { missing: String(missing), damaged: String(damaged), open: missing + damaged > 0 }];
  }));
}

/** 품목 한 줄. 문제가 없으면 건드리지 않아도 되고, [문제 있어요]를 누르면 덜 온 수량과 파손을 적는다 */
function ReceiptLine({ line, row, unit, onChange }) {
  const good = line.orderedQty - Number(row.missing || 0) - Number(row.damaged || 0);
  return (
    <li className="px-4 py-4">
      <div className="flex items-center gap-3">
        <AuthImage src={line.imageUrl} fallback={DEFAULT_ITEM_IMAGE} alt="" loading="lazy"
          className="shrink-0 w-14 h-14 rounded-[10px] object-cover bg-slate-50 border border-slate-200" />
        <div className="min-w-0 flex-1">
          <p className="text-sm font-semibold text-slate-800 break-words">{line.itemName}</p>
          <p className="text-xs text-slate-500 mt-0.5">{unit} {line.orderedQty}{line.unitDescription ? ` ${line.unitDescription}` : '개'}</p>
        </div>
        <p className="shrink-0 text-right text-xs text-slate-500">정상
          <b className={`block text-lg tabular-nums ${good < 0 ? 'text-rose-600' : good < line.orderedQty ? 'text-slate-900' : 'text-emerald-700'}`}>{good}</b>
        </p>
      </div>
      {row.open ? (
        <div className="mt-3 rounded-xl bg-slate-50 p-3 space-y-2">
          {[['missing', '덜 왔어요', 'damaged'], ['damaged', '파손됐어요', 'missing']].map(([key, label, other]) => (
            <div key={key} className="flex items-center justify-between gap-3">
              <span className="text-sm text-slate-700">{label}</span>
              <QtyInput value={row[key]} max={Math.max(0, line.orderedQty - Number(row[other] || 0))} label={`${line.itemName} ${label}`} onChange={(v) => onChange({ ...row, [key]: v })} />
            </div>
          ))}
          <button type="button" onClick={() => onChange({ missing: '0', damaged: '0', open: false })} className="text-xs text-slate-500 underline underline-offset-4">모두 정상으로 되돌리기</button>
        </div>
      ) : (
        <button type="button" onClick={() => onChange({ ...row, open: true })} aria-label={`${line.itemName} 문제 있어요`}
          className="mt-3 w-full py-2 text-sm rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50">덜 왔거나 파손됐어요</button>
      )}
    </li>
  );
}

function ReceiptForm({ role, receipt: r, reports, onStale }) {
  const navigate = useNavigate();
  const [rows, setRows] = useState(() => initialRows(r, reports));
  const [came, setCame] = useState(() => reports.flatMap((x) => x.wrongItems).map((w) => ({ itemId: w.itemId, name: w.name, quantity: String(w.quantity) })));
  const [cameOpen, setCameOpen] = useState(came.length > 0);
  const [memo, setMemo] = useState('');
  const [photo, setPhoto] = useState(null);
  const [busy, setBusy] = useState(false);

  const unit = r.resend ? '보충' : '발주';
  const numbers = r.lines.map((l) => ({ ...l, missing: Number(rows[l.orderDetailId].missing), damaged: Number(rows[l.orderDetailId].damaged) }));
  const missing = numbers.filter((l) => l.missing > 0);
  const damaged = numbers.filter((l) => l.damaged > 0);
  const hasIssue = missing.length + damaged.length + came.length > 0;

  const submit = async () => {
    const bad = r.lines.find((l) => {
      const row = rows[l.orderDetailId];
      return !whole(row.missing) || !whole(row.damaged) || Number(row.missing) + Number(row.damaged) > l.orderedQty;
    });
    if (bad) { Toast.warning(`[${bad.itemName}] 덜 온 수량과 파손을 더해 0 ~ ${bad.orderedQty}개로 입력해 주세요.`); return; }
    const badCame = came.find((c) => !whole(c.quantity) || Number(c.quantity) < 1 || Number(c.quantity) > 1000);
    if (badCame) { Toast.warning(`[${badCame.name}] 잘못 온 수량은 1 ~ 1,000개로 입력해 주세요.`); return; }

    const ok = await confirmDialog(hasIssue ? '수령 확인하고 이상 신고를 본사에 보낼까요?' : '모두 정상으로 받았나요?', {
      title: '수령 확인',
      confirmLabel: hasIssue ? '확인하고 보내기' : '수령 확인',
      danger: false,
      details: hasIssue ? [
        ...missing.map((l) => ({ label: l.itemName, value: `${l.missing}개 덜 옴` })),
        ...damaged.map((l) => ({ label: l.itemName, value: `${l.damaged}개 파손` })),
        ...came.map((c) => ({ label: c.name, value: `${c.quantity}개 잘못 옴` })),
      ] : [{ label: `${r.lines.length}개 품목`, value: `${unit} 수량대로` }],
      notes: [hasIssue ? '정상으로 받은 수량만 매장 재고에 들어갑니다.' : '받은 수량이 매장 재고에 들어갑니다.', '확인한 뒤에는 수량을 고칠 수 없습니다.'],
    });
    if (!ok) return;

    setBusy(true);
    try {
      const result = await receiveDelivery(role, r.orderId, {
        lines: numbers.map((l) => ({ orderDetailId: l.orderDetailId, goodQty: l.orderedQty - l.missing - l.damaged, damagedQty: l.damaged })),
        wrongItems: came.map((c) => ({ itemId: c.itemId, quantity: Number(c.quantity) })),
        memo: hasIssue ? memo.trim() || null : null,
      }, hasIssue ? photo : null);
      Toast.success(hasIssue ? '수령 확인하고 본사에 알렸습니다.' : '수령 확인했습니다. 매장 재고에 반영되었습니다.');
      // 신고가 생겼으면 그 신고로 (두 건이면 본사로 보낸 요청 목록으로), 없으면 수령 확인 목록으로
      const ids = result?.requestIds || [];
      navigate(ids.length === 1 ? `/${role}/requests/${ids[0]}` : ids.length > 1 ? `/${role}/requests${role === 'owner' ? '?tab=sent' : ''}` : `/${role}/receipts`, { replace: true });
    } catch (err) {
      if (isStaleDataError(err) || err?.resultCode === 'ALREADY_RECEIVED') onStale();
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_340px] gap-6 lg:gap-8 items-start">
      <div className="min-w-0 space-y-8">
        {reports.length > 0 && (
          <div className="rounded-xl bg-sky-50 px-4 py-3 text-sm text-sky-900 space-y-2 break-keep">
            {reports.map((x) => (
              <p key={x.requestId}>
                {x.items.length + x.wrongItems.length > 0
                  ? `먼저 보낸 ${x.issueTypeLabel} 신고의 수량을 채워 두었습니다. 맞는지 확인해 주세요.`
                  : `먼저 보낸 ${x.issueTypeLabel} 신고에는 수량이 없습니다. 아래에 수량을 적어 주세요.`}
                <span className="block mt-0.5 text-slate-600 whitespace-pre-line break-words">신고 내용: {x.content}</span>
              </p>
            ))}
          </div>
        )}
        <section>
          <h3 className="text-lg font-bold text-slate-900">받은 품목</h3>
          <p className="mt-1 mb-3 text-sm text-slate-600 break-keep">모두 정상이면 그대로 두세요. 문제가 있는 품목만 눌러 수량을 적으면 됩니다.</p>
          <ul className={`${card} divide-y divide-slate-100`}>
            {r.lines.map((l) => (
              <ReceiptLine key={l.orderDetailId} line={l} row={rows[l.orderDetailId]} unit={unit}
                onChange={(row) => setRows((prev) => ({ ...prev, [l.orderDetailId]: row }))} />
            ))}
          </ul>
        </section>

        <section>
          <h3 className="text-lg font-bold text-slate-900">주문하지 않은 상품이 왔나요?</h3>
          {cameOpen ? (
            <div className="mt-3 space-y-2">
              <WrongItemPicker value={came} onChange={setCame} />
              <p className="text-sm text-slate-600 break-keep">매장 재고에는 들어가지 않습니다. 본사가 확인할 때까지 뜯지 말고 보관해 주세요. 대신 못 받은 품목은 위에서 &lsquo;덜 왔어요&rsquo;에 적어 주세요.</p>
            </div>
          ) : (
            <button type="button" onClick={() => setCameOpen(true)} className="mt-3 w-full py-2.5 text-sm rounded-lg border border-slate-300 bg-white text-slate-700 hover:bg-slate-50">잘못 온 상품 추가</button>
          )}
        </section>
      </div>

      <aside className="lg:sticky lg:top-24 space-y-5">
        {hasIssue && (
          <section className={`${card} p-5 space-y-4`}>
            <h3 className="text-base font-bold text-slate-900">본사에 보낼 이상 신고</h3>
            <label className="block text-sm text-slate-700">
              설명 (선택)
              <AutoGrowTextarea minRows={3} maxLength={500} value={memo} onChange={(e) => setMemo(e.target.value)} placeholder="예: 상자 모서리가 젖어 있었습니다"
                className="block w-full mt-1 px-3 py-2 text-sm border border-slate-300 rounded-lg focus:outline-none focus:border-indigo-600" />
            </label>
            <label className="block text-sm text-slate-700">
              사진 {damaged.length + came.length > 0 ? '(올려 주시면 본사가 더 빨리 확인합니다)' : '(선택)'}
              <input type="file" accept="image/jpeg,image/png,image/webp" onChange={(e) => setPhoto(e.target.files?.[0] || null)}
                className="block w-full mt-1 text-xs text-slate-600 file:mr-3 file:px-3 file:py-2 file:rounded-lg file:border-0 file:bg-slate-100" />
            </label>
          </section>
        )}
        <section className={`${card} p-5 space-y-3`}>
          <dl className="text-sm space-y-1.5">
            {[
              ['정상', numbers.reduce((n, l) => n + l.orderedQty - l.missing - l.damaged, 0), 'text-slate-900'],
              ['덜 옴', missing.reduce((n, l) => n + l.missing, 0), 'text-rose-600'],
              ['파손', damaged.reduce((n, l) => n + l.damaged, 0), 'text-rose-600'],
              ['잘못 온 상품', came.reduce((n, c) => n + (Number(c.quantity) || 0), 0), 'text-rose-600'],
            ].filter(([, n], i) => i === 0 || n > 0).map(([label, n, cls]) => (
              <div key={label} className="flex justify-between"><dt className="text-slate-600">{label}</dt><dd className={`font-semibold tabular-nums ${cls}`}>{n}개</dd></div>
            ))}
          </dl>
          <button type="button" disabled={busy} onClick={submit}
            className="w-full py-3 text-sm font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
            {busy ? '처리 중...' : hasIssue ? '확인하고 본사에 보내기' : '모두 정상으로 수령 확인'}
          </button>
        </section>
      </aside>
    </div>
  );
}

/**
 * 수령 확인 상세 (/emp|owner/receipts/:orderId).
 * 품목마다 정상·덜 옴·파손을 나누고 잘못 온 상품을 적어, 수령 확인과 이상 신고를 한 번에 끝낸다.
 */
export default function StoreReceiptDetailPage({ role }) {
  const { orderId } = useParams();
  const [data, setData] = useState(null);
  const [failed, setFailed] = useState(false);
  const base = `/${role}`;

  const load = useCallback(() => getReceipt(role, orderId)
    .then((d) => { setData(d); setFailed(false); })
    .catch(() => setFailed(true)), [role, orderId]);
  useEffect(() => { load(); }, [load]);

  if (failed || !data) {
    return (
      <div className="max-w-6xl mx-auto space-y-4">
        <BackButton to={`${base}/receipts`} history />
        {failed ? (
          <div className={`${card} pb-8 text-center`}>
            <EmptyState message="이미 수령 확인했거나 지금 수령 확인할 수 없는 배송입니다." />
            <Link to={`${base}/deliveries/${orderId}`} className="text-sm font-semibold text-indigo-700 underline underline-offset-4">배송 상세 보기</Link>
          </div>
        ) : <div className="py-20 flex justify-center"><Spinner size="lg" /></div>}
      </div>
    );
  }

  const { receipt: r, reports } = data;
  return (
    <div className="max-w-6xl mx-auto space-y-6">
      <div className="space-y-3">
        <BackButton to={`${base}/receipts`} history />
        <div className="flex items-center justify-between gap-3 flex-wrap">
          <h2 className="text-2xl font-bold text-slate-900">{r.resend ? '보충분 수령 확인' : '수령 확인'}</h2>
          <Link to={`${base}/deliveries/${r.orderId}`} className="shrink-0 px-4 py-2 text-sm font-semibold rounded-full border border-indigo-600 text-indigo-700 hover:bg-indigo-50">배송 상세 보기</Link>
        </div>
      </div>
      <InfoTable rows={[
        ['발주번호', <b>#{r.orderId}</b>],
        ['발주한 사람', <PersonName name={r.requestUserName} />],
        [r.resend ? '다시 보낸 때' : '출발', formatDateTime(r.shippedAt)],
        r.expectedDate && ['도착 예정일', <ExpectedDateText date={r.expectedDate} open={r.deliveryStatus === 'SHIPPING'} />],
        !r.resend && ['배송', `${r.deliveryStatus === 'SHIPPING' ? '배송 중' : `배송 완료 ${formatDateTime(r.deliveredAt)}`}${r.trackingNumber ? ` · ${r.carrier || ''} ${r.trackingNumber}` : ''}`],
      ]} />
      <ReceiptForm role={role} receipt={r} reports={reports} onStale={load} />
    </div>
  );
}
