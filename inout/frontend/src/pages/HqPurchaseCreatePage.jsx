import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { getHqPurchaseItems, createHqPurchase, getDetail } from '../api/orderAdmApi';
import { Toast } from '../utils/toast';
import { confirmDialog } from '../utils/dialog';
import { costSum, costSumText, signedWon } from '../utils/sales';
import { ModalSummary, ModalNotes, ModalButtons } from '../components/common/ModalFrame';
import BackButton from '../components/common/BackButton';
import Spinner from '../components/common/Spinner';

const inputCls = 'w-full px-3 py-2.5 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30';
// 협력사 고르기 값: 주 협력사가 없는 상품의 기본 협력사는 vendorId가 null이라 문자열 키로 바꿔 쓴다
const keyOf = (vendorId) => (vendorId == null ? 'default' : String(vendorId));
const EMPTY_LINE = { itemId: '', vendorKey: '', qty: '', note: '' };

/** 오늘 + n일을 'YYYY-MM-DD'로 (서버도 같은 계산으로 검사한다: 오늘 + 협력사 입고 기간) */
const dateAfter = (days) => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};

const PURPOSES = [
  { value: 'REGULAR', label: '정기 보충', desc: '평소 쓰는 만큼 채우기' },
  { value: 'NEW_ITEM', label: '신상품 첫 입고', desc: '처음 들여오는 상품' },
  { value: 'PROMOTION', label: '행사·시즌 물량', desc: '행사·명절 등 늘어날 수요' },
  { value: 'URGENT', label: '긴급 보충', desc: '품절·급한 부족분' },
];

function Section({ step, title, desc, children }) {
  return (
    <section className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-3">
      <div>
        <h3 className="text-base font-bold text-slate-800">
          <span className="inline-flex w-6 h-6 mr-2 items-center justify-center rounded-full bg-indigo-50 text-indigo-600 text-xs align-middle">{step}</span>
          {title}
        </h3>
        {desc && <p className="text-xs text-slate-500 mt-1">{desc}</p>}
      </div>
      {children}
    </section>
  );
}

/**
 * [상품·재고 › 입고 › 입고 요청 작성] — 예전 창(모달)의 내용을 페이지로 옮기고, 입고를 더 자세히 정할 수 있게 했다.
 * 1) 입고 구분·나눠 받기  2) 상품 → 협력사(주·대체, 입고 기간을 보고) → 수량 · 품목별 요청 사항
 * 3) 협력사별 희망 입고일  4) 협력사 전달 메모  → 요약 확인 후 만들기.
 * 고른 협력사가 다르면 서버가 협력사별로 입고 요청을 나눠 만들고, 공장·협력사가 받아들이기를 기다린다.
 */
export default function HqPurchaseCreatePage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  // [공장] 화면에서 고른 상품으로 들어온 경우: ?make=상품,상품 → 상품마다 기본 공급처(공장, 생산 중단이면 주 협력사)가 골라진 줄을 미리 만든다
  const make = params.get('make');
  // 공장이 만들 수 없거나 협력사가 거절해 닫은 요청에서 온 경우: ?from=요청번호 → 같은 상품·수량을 다른 협력사로 채운다
  const from = params.get('from');
  const homePath = make ? '/admin/factory' : '/admin/inbound';
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [lines, setLines] = useState([EMPTY_LINE]);
  const [purpose, setPurpose] = useState('REGULAR');
  const [allowPartial, setAllowPartial] = useState(true);
  const [desired, setDesired] = useState({});   // 협력사 키 → 희망 입고일 (안 고르면 가장 빠른 날)
  const [memo, setMemo] = useState('');
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    let alive = true;
    Promise.all([getHqPurchaseItems(), from ? getDetail(from) : null])
      .then(([it, closed]) => {
        if (!alive) return;
        const list = Array.isArray(it) ? [...it].sort((a, b) => a.name.localeCompare(b.name, 'ko')) : [];
        setItems(list);
        if (closed) {
          const refill = (closed.items || []).filter((l) => l.status === 'APPROVED').flatMap((l) => {
            const item = list.find((i) => i.itemId === l.itemId);
            // 거절한 협력사 말고 다른 곳을 먼저 고른다. 다른 곳이 없으면 그대로 두고 사람이 정한다
            const suppliers = item?.vendors.filter((v) => !v.factory) || [];
            const vendor = suppliers.find((v) => v.name !== closed.vendorName) || suppliers[0];
            return vendor ? [{ itemId: String(l.itemId), vendorKey: keyOf(vendor.vendorId), qty: String(l.quantity), note: l.lineNote || '' }] : [];
          });
          if (refill.length) setLines(refill);
          setPurpose('URGENT');
          setMemo(closed.production ? `생산 요청 #${closed.orderRequestId} 생산 불가로 대신 요청` : `입고 요청 #${closed.orderRequestId} 대신 다시 요청`);
          return;
        }
        const wanted = new Set((make || '').split(',').filter(Boolean));
        // 그사이 연결이 풀린 상품은 공장이 목록에 없으므로 넣지 않는다
        const preset = list.filter((i) => wanted.has(String(i.itemId)) && i.vendors.some((v) => v.factory));
        if (preset.length) setLines(preset.map((i) => ({ ...EMPTY_LINE, itemId: String(i.itemId), vendorKey: keyOf(i.vendors[0].vendorId) })));
        if (preset.length < wanted.size) Toast.warning('공장 연결이 바뀐 상품은 빼고 채웠습니다.');
      })
      .catch(() => {})
      .finally(() => alive && setLoading(false));
    return () => { alive = false; };
  }, [make, from]);

  const itemById = useMemo(() => Object.fromEntries(items.map((i) => [String(i.itemId), i])), [items]);
  const chosen = new Set(lines.map((l) => l.itemId).filter(Boolean));

  const setLine = (idx, patch) => setLines((prev) => prev.map((l, i) => (i === idx ? { ...l, ...patch } : l)));
  const pickItem = (idx, itemId) => {
    const it = itemById[itemId];
    // 상품을 바꾸면 그 상품의 기본 공급처(목록의 맨 앞)로 다시 고른다
    setLine(idx, { itemId, vendorKey: it ? keyOf(it.vendors[0]?.vendorId) : '' });
  };
  const removeLine = (idx) => setLines((prev) => (prev.length === 1 ? [EMPTY_LINE] : prev.filter((_, i) => i !== idx)));

  const vendorOf = (l) => itemById[l.itemId]?.vendors.find((v) => keyOf(v.vendorId) === l.vendorKey);
  const filled = lines.filter((l) => l.itemId && vendorOf(l) && Number.isInteger(Number(l.qty)) && Number(l.qty) >= 1);
  // 금액은 고른 공급처에서 들여오는 값([원가 관리])으로 본다. 적지 않은 상품은 null
  const costOf = (l) => { const unit = vendorOf(l).unitCost; return unit == null ? null : Number(l.qty) * unit; };
  const total = costSumText(costSum(filled.map(costOf)));
  // 협력사별로 몇 건으로 나뉘는지 + 희망 입고일
  const groups = filled.reduce((m, l) => {
    const v = vendorOf(l);
    const k = keyOf(v.vendorId);
    m[k] = m[k] || { key: k, vendorId: v.vendorId, name: v.name, factory: !!v.factory, leadTimeDays: v.leadTimeDays, earliest: dateAfter(v.leadTimeDays), count: 0, costs: [] };
    m[k].count += 1;
    m[k].costs.push(costOf(l));
    return m;
  }, {});
  const groupList = Object.values(groups).map((g) => ({ ...g, amount: costSumText(costSum(g.costs)), date: desired[g.key] && desired[g.key] >= g.earliest ? desired[g.key] : g.earliest }));
  const purposeLabel = PURPOSES.find((p) => p.value === purpose)?.label;
  // 협력사 구매는 대금이 나가고, 공장 생산 요청은 대금 없이 생산 원가만 본다
  const buying = groupList.filter((g) => !g.factory);
  const making = groupList.filter((g) => g.factory);
  const totalOf = (list) => costSumText(costSum(list.flatMap((g) => g.costs)));
  const groupLabel = (g) => (g.factory ? `[생산] ${g.name} · ${g.date} 입고` : `${g.name} · ${g.date} 입고`);
  const totalRows = making.length === 0
    ? [{ label: groupList.length > 1 ? `합계 · 입고 요청 ${groupList.length}건으로 나뉨` : '합계', value: total, strong: true }]
    : [
      ...(buying.length > 0 ? [{ label: '구매 합계 (협력사 대금)', value: totalOf(buying), strong: true }] : []),
      { label: '생산 원가 (대금 없음)', value: totalOf(making), strong: buying.length === 0 },
    ];

  const submit = async () => {
    if (filled.length === 0) { Toast.warning('상품과 수량(1개 이상)을 한 줄 이상 넣어 주세요.'); return; }
    if (filled.length !== lines.filter((l) => l.itemId || l.qty || l.note).length) {
      Toast.warning('상품이나 수량이 비어 있는 줄이 있습니다. 채우거나 지워 주세요.');
      return;
    }
    const ok = await confirmDialog(
      groupList.length > 1 ? `입고처 ${groupList.length}곳에 입고 요청 ${groupList.length}건을 보낼까요?`
        : groupList[0].factory ? `${groupList[0].name}에 생산 요청을 보낼까요?` : `${groupList[0].name}에 입고 요청을 보낼까요?`,
      {
        title: '입고 요청 확인',
        details: [
          { label: '입고 구분', value: purposeLabel },
          { label: '나눠 받기', value: allowPartial ? '허용' : '안 함 (한 번에 받기)' },
          ...groupList.map((g) => ({ label: groupLabel(g), value: `${g.count}개 상품 · ${g.amount}` })),
          ...totalRows,
        ],
        notes: [
          ...(groupList.length > 1 ? ['입고처가 달라 입고처마다 입고 요청이 따로 만들어집니다.'] : []),
          ...(making.length > 0 ? ['자체 공장 줄은 구매 발주가 아니라 생산 요청으로 만들어집니다. 대금은 없고, 출고 때 로트 번호를 적습니다.'] : []),
          ...(buying.length > 0 ? ['협력사 줄은 협력사의 답을 기다립니다. 받아들이면 상세에서 [협력사 수락]을 눌러 주세요.'] : []),
          ...(making.length > 0 ? ['공장 줄은 공장이 만들기 시작하면 상세에서 [생산 시작]을 눌러 주세요.'] : []),
          '받아들인 요청은 [입고 예정]으로 넘어가고, 도착하면 [입고 검수]에서 받은 만큼 본사 재고가 늘어납니다.',
        ],
        confirmLabel: '입고 요청 만들기',
        cancelLabel: '다시 확인',
      });
    if (!ok) return;
    setSaving(true);
    try {
      const res = await createHqPurchase({
        items: filled.map((l) => ({
          itemId: Number(l.itemId), vendorId: vendorOf(l).vendorId, quantity: Number(l.qty), note: l.note.trim() || null,
        })),
        memo: memo.trim() || null,
        purpose,
        allowPartial,
        // 가장 빠른 날보다 늦게 고른 협력사만 보낸다 (안 보내면 입고 기간대로)
        schedules: groupList.filter((g) => g.date > g.earliest).map((g) => ({ vendorId: g.vendorId, desiredDate: g.date })),
      });
      const ids = res?.orderIds || [];
      if (ids.length === 1) {
        Toast.success(groupList[0].factory
          ? `생산 요청 #${ids[0]}을 만들었습니다. 공장이 만들기 시작하면 [생산 시작]을 눌러 주세요.`
          : `입고 요청 #${ids[0]}을 보냈습니다. 협력사가 받아들이면 [협력사 수락]을 눌러 주세요.`);
        navigate(`/admin/inbound/${ids[0]}`, { replace: true });
      } else {
        Toast.success(`입고처별로 입고 요청 ${ids.length}건(${ids.map((id) => `#${id}`).join(', ')})을 만들었습니다.`);
        navigate('/admin/inbound?kind=sent', { replace: true });
      }
    } catch {
      /* 오류 문구는 인터셉터가 보여 준다 */
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="space-y-5 max-w-4xl mx-auto pb-10">
      <div>
        <BackButton to={homePath} history className="mb-3" />
        <h2 className="text-xl font-bold text-slate-800">입고 요청 작성</h2>
        <p className="text-sm text-slate-500 mt-0.5">상품을 고르고, 사 올 협력사나 만들 자체 공장을 입고 기간을 보고 고릅니다. 공장·협력사가 받아들이면 입고 예정으로 넘어갑니다.</p>
      </div>

      {loading ? (
        <div className="py-16 flex justify-center"><Spinner /></div>
      ) : (
        <>
          <Section step="1" title="입고 구분" desc="왜 들여오는지 고르면 입고 상세와 목록에서 구분해 볼 수 있습니다.">
            <div role="radiogroup" aria-label="입고 구분" className="grid grid-cols-2 sm:grid-cols-4 gap-2">
              {PURPOSES.map((p) => {
                const on = purpose === p.value;
                return (
                  <button key={p.value} type="button" role="radio" aria-checked={on} onClick={() => setPurpose(p.value)}
                    className={`text-left rounded-xl border px-3 py-2.5 transition-colors ${
                      on ? 'border-indigo-600 bg-indigo-50 ring-1 ring-indigo-600' : 'border-slate-200 hover:bg-slate-50'}`}>
                    <span className={`block text-sm font-semibold ${on ? 'text-indigo-700' : 'text-slate-700'}`}>{p.label}</span>
                    <span className="block text-[11px] text-slate-500 mt-0.5">{p.desc}</span>
                  </button>
                );
              })}
            </div>
          </Section>

          <Section step="2" title="상품 · 협력사 · 수량"
            desc="자체 공장이 만드는 상품은 공장이, 나머지는 주 협력사가 먼저 골라집니다. 공장이 생산 중단이면 주 협력사가 골라집니다.">
            {lines.map((l, idx) => {
              const it = itemById[l.itemId];
              const fastest = it ? Math.min(...it.vendors.filter((v) => !v.paused).map((v) => v.leadTimeDays)) : null;
              const unitCost = vendorOf(l)?.unitCost;
              const sub = unitCost != null && Number(l.qty) > 0 ? Number(l.qty) * unitCost : 0;
              return (
                <div key={idx} className="rounded-xl border border-slate-200 p-3 space-y-2">
                  <div className="flex items-center gap-2">
                    <span className="shrink-0 w-6 text-center text-xs font-semibold text-slate-400">{idx + 1}</span>
                    <select aria-label={`${idx + 1}번째 상품`} value={l.itemId} onChange={(e) => pickItem(idx, e.target.value)}
                      className={`${inputCls} flex-1 min-w-0`}>
                      <option value="">상품 고르기</option>
                      {items.map((i) => (
                        <option key={i.itemId} value={String(i.itemId)} disabled={chosen.has(String(i.itemId)) && String(i.itemId) !== l.itemId}>
                          {i.name}{i.vendors.length > 1 ? ` (입고처 ${i.vendors.length}곳)` : ''}
                        </option>
                      ))}
                    </select>
                    <input type="number" inputMode="numeric" min="1" placeholder="수량" aria-label={`${idx + 1}번째 수량`}
                      value={l.qty} onChange={(e) => setLine(idx, { qty: e.target.value })}
                      className="w-24 px-3 py-2.5 text-base sm:text-sm text-right border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/30" />
                    <button type="button" onClick={() => removeLine(idx)} aria-label={`${idx + 1}번째 줄 지우기`}
                      className="shrink-0 w-9 h-9 rounded-full text-slate-400 hover:text-rose-600 hover:bg-rose-50">✕</button>
                  </div>
                  {it && (
                    <div className="pl-8 space-y-2">
                      <select aria-label={`${idx + 1}번째 협력사`} value={l.vendorKey} onChange={(e) => setLine(idx, { vendorKey: e.target.value })}
                        disabled={it.vendors.length === 1} className={`${inputCls} disabled:bg-slate-50 disabled:text-slate-600`}>
                        {it.vendors.map((v) => (
                          <option key={keyOf(v.vendorId)} value={keyOf(v.vendorId)} disabled={v.paused}>
                            {v.factory
                              ? `${v.name} · 생산 ${v.leadTimeDays}일 · 자체 공장${v.paused ? ' (생산 중단 중)' : ' (생산 요청)'}`
                              : `${v.name} · 입고 ${v.leadTimeDays}일${v.primary ? ' · 주 협력사' : ' · 대체'}`}
                            {it.vendors.length > 1 && !v.paused && v.leadTimeDays === fastest ? ' · 가장 빠름' : ''}
                          </option>
                        ))}
                      </select>
                      <input maxLength={100} value={l.note} onChange={(e) => setLine(idx, { note: e.target.value })}
                        aria-label={`${idx + 1}번째 품목별 요청 사항`}
                        placeholder="품목별 요청 사항 (선택) · 예: 유통기한 6개월 이상, 박스 단위로" className={inputCls} />
                      <p className="text-xs text-slate-500 flex flex-wrap gap-x-1">
                        <span>창고 재고 {it.currentStock.toLocaleString()} · 안전재고 {it.minStockLevel.toLocaleString()}</span>
                        {it.onOrder > 0 && <span className="text-amber-700 font-semibold">· 이미 주문 중 {it.onOrder.toLocaleString()}</span>}
                        <span>· {vendorOf(l)?.factory ? '생산 원가' : '매입가'} {unitCost == null ? '없음' : signedWon(unitCost)}{it.unitDescription ? ` (${it.unitDescription})` : ''}</span>
                        {sub > 0 && <span className="ml-auto font-semibold text-slate-700">소계 {signedWon(sub)}</span>}
                      </p>
                    </div>
                  )}
                </div>
              );
            })}
            <button type="button" onClick={() => setLines((prev) => [...prev, EMPTY_LINE])}
              disabled={lines.length >= items.length}
              className="w-full py-2 text-sm rounded-xl border border-dashed border-slate-300 text-slate-600 hover:bg-slate-50 disabled:opacity-40">
              + 상품 줄 추가
            </button>
            <ModalNotes notes={['"이미 주문 중"은 AI 초안·보낸 요청·입고 예정에 있어 곧 들어올 수량입니다. 겹쳐 주문하지 않았는지 확인해 주세요.']} />
          </Section>

          <Section step="3" title="입고처별 입고 일정"
            desc="협력사·공장마다 입고 요청이 따로 나갑니다. 희망 입고일은 입고 기간(공장은 생산 기간)보다 앞당길 수 없고, 늦게 받고 싶을 때만 바꾸세요.">
            {groupList.length === 0 ? (
              <p className="text-sm text-slate-400 py-2">상품과 수량을 넣으면 입고처별 일정이 나옵니다.</p>
            ) : (
              <ul className="space-y-2">
                {groupList.map((g) => (
                  <li key={g.key} className="rounded-xl border border-slate-200 p-3 flex flex-wrap items-center gap-3">
                    <div className="flex-1 min-w-[12rem]">
                      <p className="text-sm font-semibold text-slate-800">
                        {g.name}
                        {g.factory && <span className="ml-2 align-middle inline-flex px-2 py-0.5 rounded-full text-[10px] font-bold bg-amber-100 text-amber-800 border border-amber-200">생산 요청</span>}
                      </p>
                      <p className="text-xs text-slate-500">
                        {g.factory ? `생산 ${g.leadTimeDays}일` : `입고 ${g.leadTimeDays}일`} · {g.count}개 상품 · {g.factory ? `생산 원가 ${g.amount} · 대금 없음` : g.amount} · 가장 빠른 입고일 {g.earliest}
                      </p>
                    </div>
                    <label className="flex items-center gap-2 text-sm text-slate-600">
                      희망 입고일
                      <input type="date" min={g.earliest} value={g.date}
                        onChange={(e) => setDesired((prev) => ({ ...prev, [g.key]: e.target.value }))}
                        className="px-3 py-2 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30" />
                    </label>
                  </li>
                ))}
              </ul>
            )}
          </Section>

          <Section step="4" title="나눠 받기" desc="물건이 덜 왔을 때 어떻게 할지 미리 정합니다. 입고 검수 때 이 설정을 따릅니다.">
            <div role="radiogroup" aria-label="나눠 받기" className="grid sm:grid-cols-2 gap-2">
              {[
                { v: true, label: '허용', desc: '덜 오면 받은 만큼 입고하고, 남은 수량은 기다렸다가 다시 받습니다.' },
                { v: false, label: '한 번에 받기', desc: '덜 오면 기다리지 않고 받은 만큼만 입고한 뒤 남은 수량은 취소합니다.' },
              ].map((o) => {
                const on = allowPartial === o.v;
                return (
                  <button key={o.label} type="button" role="radio" aria-checked={on} onClick={() => setAllowPartial(o.v)}
                    className={`text-left rounded-xl border px-3 py-2.5 transition-colors ${
                      on ? 'border-indigo-600 bg-indigo-50 ring-1 ring-indigo-600' : 'border-slate-200 hover:bg-slate-50'}`}>
                    <span className={`block text-sm font-semibold ${on ? 'text-indigo-700' : 'text-slate-700'}`}>{o.label}</span>
                    <span className="block text-[11px] text-slate-500 mt-0.5">{o.desc}</span>
                  </button>
                );
              })}
            </div>
          </Section>

          <Section step="5" title="협력사 전달 메모" desc="선택 · 모든 입고 요청에 같이 적힙니다.">
            <input id="hq-memo" aria-label="협력사 전달 메모" maxLength={200} value={memo} onChange={(e) => setMemo(e.target.value)}
              placeholder="예: 오전 입고 부탁드립니다, 연말 행사 물량" className={inputCls} />
          </Section>

          <section className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-4">
            <h3 className="text-base font-bold text-slate-800">요약</h3>
            <ModalSummary rows={[
              { label: '입고 구분', value: purposeLabel },
              { label: '나눠 받기', value: allowPartial ? '허용' : '한 번에 받기' },
              ...groupList.map((g) => ({ label: `${groupLabel(g)} (${g.count}개 상품)`, value: g.amount })),
              ...totalRows,
            ]} />
            <ModalButtons onCancel={() => navigate(homePath)} onConfirm={submit} busy={saving}
              disabled={filled.length === 0} confirmLabel="입고 요청 만들기" />
          </section>
        </>
      )}
    </div>
  );
}
