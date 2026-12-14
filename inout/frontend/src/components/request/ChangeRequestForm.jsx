import { useEffect, useState } from 'react';
import { createChangeRequest, getRequestTargets } from '../../api/changeRequestApi';
import { Toast } from '../../utils/toast';
import { toFieldErrors } from '../../api/apiClient';
import IssueItemPicker from './IssueItemPicker';
import WrongItemPicker from './WrongItemPicker';
import { categoriesFor, DELIVERY_ISSUE_TYPES } from '../../utils/changeRequest';

const inputCls = 'w-full px-3 py-2.5 text-sm border border-slate-300 rounded-xl focus:outline-none focus:ring-2 focus:ring-indigo-500/40';

/**
 * 수정 요청 작성 창 (휴대폰에서는 아래에서 올라오는 시트).
 * preset: { category, issueType, refType, refId, refLabel, title } — 다른 화면에서 열 때 미리 채운다.
 *   category를 주면 종류를 바꿀 수 없다 (예: 배송 상세의 이상 신고). 이때는 고를 칸 대신 글자로 보여 준다.
 *
 * 배송 이상은 세부 종류(수량 부족·파손·오배송·기타)를 탭으로 고른다. 수량 부족·파손·오배송은 발주와 품목·수량도 고른다
 * (본사가 이 수량으로 재고와 환불을 처리한다).
 * 제목·내용은 직원이 직접 고치기 전까지 고른 종류에 맞춰 바뀐다.
 */
export default function ChangeRequestForm({ role = 'emp', preset = {}, onClose, onDone }) {
  const categories = categoriesFor(role);
  const categoryFixed = Boolean(preset.category);

  const issueOf = (value) => DELIVERY_ISSUE_TYPES.find((t) => t.value === value);
  const autoTitle = (type) => {
    const label = issueOf(type)?.label;
    if (!label) return preset.title || '';
    return preset.refLabel ? `${preset.refLabel} ${label}` : label === '오배송' ? label : `배송 ${label}`;
  };
  const autoContent = (type) => issueOf(type)?.template ?? '';

  const initialIssue = preset.issueType || null;
  const [form, setForm] = useState({
    category: preset.category || categories[0].value,
    issueType: initialIssue,
    title: preset.title || autoTitle(initialIssue),
    content: initialIssue ? autoContent(initialIssue) : (preset.content || ''),
  });
  // 직원이 직접 고친 칸은 종류를 바꿔도 덮어쓰지 않는다
  const [touched, setTouched] = useState({ title: Boolean(preset.title), content: false });
  const orderFixed = preset.refType === 'ORDER';
  const [orderId, setOrderId] = useState(orderFixed ? preset.refId : null);
  const [quantities, setQuantities] = useState({});
  const [came, setCame] = useState([]);   // 잘못 온 상품 (오배송)
  const [target, setTarget] = useState(null);   // 점주가 바로 고칠 대상 (매장 재고·발주·연차)
  const [targetCount, setTargetCount] = useState(null);   // 고를 수 있는 대상 수 (아직 모르면 null)
  const [needsReceipt, setNeedsReceipt] = useState(false);   // 아직 수령 확인하지 않은 발주를 골랐는지
  const [photo, setPhoto] = useState(null);
  const [errors, setErrors] = useState({});
  const [saving, setSaving] = useState(false);

  const selected = categories.find((c) => c.value === form.category);
  const targetMeta = preset.refId ? null : selected?.target;   // 다른 화면에서 대상을 정해 열었으면 고르지 않는다
  const isDelivery = form.category === 'DELIVERY_ISSUE';
  const isWrong = isDelivery && form.issueType === 'WRONG_ITEM';
  const needsItems = isDelivery && ['SHORTAGE', 'DAMAGED', 'WRONG_ITEM'].includes(form.issueType);
  const photoRecommended = isDelivery && ['DAMAGED', 'WRONG_ITEM'].includes(form.issueType);

  const pickIssue = (type) => setForm((f) => ({
    ...f,
    issueType: type,
    title: touched.title ? f.title : autoTitle(type),
    content: touched.content ? f.content : autoContent(type),
  }));

  const pickCategory = (category) => {
    const next = categories.find((c) => c.value === category);
    setTarget(null);
    setTargetCount(null);
    setForm((f) => ({ ...f, category, title: touched.title ? f.title : '', content: touched.content ? f.content : (next?.template || '') }));
  };
  const pickTarget = (option) => {
    setTarget(option);
    if (!touched.title) setForm((f) => ({ ...f, title: option ? `${option.name} ${targetMeta.title}` : '' }));
  };

  const submit = async () => {
    if (isDelivery && !form.issueType) {
      Toast.warning('어떤 배송 문제인지 골라 주세요.');
      return;
    }
    const items = needsItems
      ? Object.entries(quantities).map(([id, q]) => ({ orderDetailId: Number(id), quantity: Number(q) })).filter((i) => i.quantity > 0) : [];
    if (needsItems && !orderId) {
      Toast.warning('어느 발주인지 골라 주세요.');
      return;
    }
    if (isWrong && (came.length === 0 || came.some((c) => !(Number.isInteger(Number(c.quantity)) && Number(c.quantity) >= 1)))) {
      Toast.warning('잘못 온 상품을 고르고 수량을 1개 이상 적어 주세요.');
      return;
    }
    if (needsItems && !isWrong && items.length === 0) {
      Toast.warning('해당하는 품목에 수량을 적어 주세요.');
      return;
    }
    if (targetMeta && !target && targetCount !== 0) {
      Toast.warning(targetMeta.ask);
      return;
    }
    if (selected?.template && form.content.trim() === selected.template.trim()) {
      Toast.warning('내용에 무엇을 어떻게 바꿀지 적어 주세요.');
      return;
    }
    const picked = isDelivery && orderId;
    setSaving(true);
    setErrors({});
    try {
      await createChangeRequest({
        category: form.category,
        issueType: isDelivery ? form.issueType : null,
        refType: picked ? 'ORDER' : target ? targetMeta.refType : (preset.refType || 'NONE'),
        refId: picked ? orderId : target ? target.id : (preset.refId ?? null),
        items,
        wrongItems: isWrong ? came.map((c) => ({ itemId: c.itemId, quantity: Number(c.quantity) })) : [],
        title: form.title,
        content: form.content,
      }, photo);
      Toast.success(selected?.handler === 'HQ' ? '본사에 요청을 보냈습니다.' : '점주에게 요청을 보냈습니다.');
      onDone?.(selected?.handler);
      onClose();
    } catch (err) {
      setErrors(toFieldErrors(err?.errors));
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-end sm:items-center justify-center">
      <div className="absolute inset-0 bg-slate-900/40" onClick={onClose} />
      <div className="relative bg-white w-full sm:max-w-md rounded-t-2xl sm:rounded-2xl shadow-2xl max-h-[90vh] overflow-y-auto">
        <div className="flex items-center justify-between px-5 py-3 border-b border-slate-100">
          <h3 className="text-sm font-bold text-slate-800">{isDelivery ? '배송 이상 신고' : '수정 요청'}</h3>
          <button onClick={onClose} className="text-slate-400 hover:text-slate-700 px-2">닫기</button>
        </div>
        <div className="p-5 space-y-4">
          {preset.refLabel && (
            <div className="px-3 py-2 rounded-xl bg-slate-50 text-xs text-slate-600">대상: <b>{preset.refLabel}</b></div>
          )}

          {categoryFixed ? (
            <div>
              <p className="text-xs font-semibold text-slate-600">요청 종류</p>
              <p className={`${inputCls} mt-1 bg-slate-50 text-slate-800`}>{selected?.label.replace(/ \(.*\)$/, '')}</p>
            </div>
          ) : (
            <div>
              <label htmlFor="cr-category" className="text-xs font-semibold text-slate-600">요청 종류</label>
              <select id="cr-category" value={form.category}
                onChange={(e) => pickCategory(e.target.value)}
                className={`${inputCls} mt-1 bg-white`}>
                {categories.map((c) => <option key={c.value} value={c.value}>{c.label}</option>)}
              </select>
            </div>
          )}

          {/* 받는 곳 — 요청 종류에 따라 서버가 정한다 (배송 이상·상품 정보 오류 → 본사, 나머지 → 우리 매장 점주). 고칠 수 없다 */}
          <RecipientField handler={selected?.handler} />

          {targetMeta && <TargetPicker key={form.category} category={form.category} meta={targetMeta} value={target} onPick={pickTarget} onCount={setTargetCount} />}

          {isDelivery && (
            <div>
              <p className="text-xs font-semibold text-slate-600 mb-1.5">어떤 문제인가요?</p>
              <div role="tablist" aria-label="배송 이상 종류" className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                {DELIVERY_ISSUE_TYPES.map((t) => {
                  const on = form.issueType === t.value;
                  return (
                    <button key={t.value} type="button" role="tab" aria-selected={on} onClick={() => pickIssue(t.value)}
                      className={`px-2 py-2.5 rounded-xl border text-left transition-colors ${
                        on ? 'border-indigo-600 bg-indigo-50 text-indigo-700' : 'border-slate-200 text-slate-700 hover:bg-slate-50'}`}>
                      <span className="block text-sm font-semibold">{t.label}</span>
                      <span className={`block text-[11px] mt-0.5 ${on ? 'text-indigo-600' : 'text-slate-400'}`}>{t.hint}</span>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {isDelivery && form.issueType && (
            <IssueItemPicker role={role} orderId={orderId} orderFixed={orderFixed} onOrder={(next) => { setOrderId(next); setQuantities({}); }}
              withItems={needsItems} issueLabel={{ DAMAGED: '파손된', WRONG_ITEM: '주문했는데 못 받은' }[form.issueType] || '덜 온'} quantities={quantities} onQuantities={setQuantities} onNeedsReceipt={setNeedsReceipt} />
          )}
          {!(needsItems && needsReceipt) && <>
          {isWrong && (
            <div>
              <p className="text-xs font-semibold text-slate-600 mb-1">대신 온(잘못 온) 상품과 수량</p>
              <WrongItemPicker value={came} onChange={setCame} />
              <p className="text-xs text-slate-500 mt-1 break-keep">잘못 온 상품은 매장 재고에 넣지 말고, 본사가 확인할 때까지 뜯지 않고 보관해 주세요.</p>
            </div>
          )}

          <div>
            <input type="text" maxLength={100} placeholder={isDelivery ? '제목 (예: 원두 2봉 덜 옴)' : '제목'} value={form.title}
              onChange={(e) => { setTouched((t) => ({ ...t, title: true })); setForm({ ...form, title: e.target.value }); }}
              className={inputCls} />
            {errors.title && <p className="text-xs text-rose-600 mt-1">{errors.title}</p>}
          </div>
          <div>
            <textarea rows={5} maxLength={1000} placeholder="무엇을 어떻게 고쳐 달라는지 적어 주세요." value={form.content}
              onChange={(e) => { setTouched((t) => ({ ...t, content: true })); setForm({ ...form, content: e.target.value }); }}
              className={`${inputCls} resize-none`} />
            {errors.content && <p className="text-xs text-rose-600 mt-1">{errors.content}</p>}
          </div>
          <label className="block">
            <span className="text-xs font-semibold text-slate-600">
              사진 {photoRecommended ? <b className="text-rose-600">(올려 주시면 본사가 바로 확인할 수 있어요)</b> : '(선택)'}
            </span>
            <input type="file" accept="image/jpeg,image/png,image/webp" capture="environment"
              onChange={(e) => setPhoto(e.target.files?.[0] || null)}
              className="block w-full mt-1 text-xs text-slate-600 file:mr-3 file:px-3 file:py-2 file:rounded-lg file:border-0 file:bg-slate-100" />
          </label>
          <button onClick={submit} disabled={saving}
            className="w-full py-3 text-sm font-bold rounded-xl bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50">
            {saving ? '보내는 중...' : '요청 보내기'}
          </button>
          </>}
        </div>
      </div>
    </div>
  );
}

/** 점주가 바로 고칠 수 있게 어느 재고·발주·연차인지 고른다. 고를 것이 없으면 고르지 않고 보낼 수 있다 */
function TargetPicker({ category, meta, value, onPick, onCount }) {
  const [options, setOptions] = useState(null);
  useEffect(() => {
    let alive = true;
    getRequestTargets(category)
      .then((list) => { if (alive) { setOptions(list || []); onCount((list || []).length); } })
      .catch(() => { if (alive) { setOptions([]); onCount(0); } });
    return () => { alive = false; };
  }, [category, onCount]);

  return (
    <div>
      <label htmlFor="cr-target" className="text-xs font-semibold text-slate-600">{meta.label}</label>
      {options?.length === 0 ? <p className="mt-1 px-3 py-2.5 rounded-xl bg-slate-50 text-sm text-slate-600 break-keep">{meta.empty}</p> : (
        <select id="cr-target" value={value?.id || ''} disabled={!options} onChange={(e) => onPick(options.find((o) => o.id === Number(e.target.value)) || null)}
          className={`${inputCls} mt-1 bg-white`}>
          <option value="">{options ? '골라 주세요' : '불러오는 중...'}</option>
          {(options || []).map((o) => <option key={o.id} value={o.id}>{o.name} · {o.detail}</option>)}
        </select>
      )}
      {meta.hint && <p className="text-xs text-slate-500 mt-1 break-keep">{meta.hint}</p>}
    </div>
  );
}

/** 받는 곳 칸: 요청 종류 아래에 따로 보여 주되, 바꿀 수 없다는 것이 보이게 잠금 표시를 단다. */
function RecipientField({ handler }) {
  const isHq = handler === 'HQ';
  return (
    <div>
      <p id="cr-recipient-label" className="text-xs font-semibold text-slate-600">받는 곳</p>
      <div role="group" aria-labelledby="cr-recipient-label" aria-describedby="cr-recipient-hint"
        className="mt-1 flex items-center justify-between gap-3 px-3 py-2.5 rounded-xl border border-slate-200 bg-slate-50">
        <span className="flex items-center gap-2 text-sm text-slate-800">
          <span className={`w-2 h-2 rounded-full ${isHq ? 'bg-indigo-600' : 'bg-emerald-500'}`} aria-hidden="true" />
          {isHq ? '본사' : '우리 매장 점주'}
        </span>
        <span className="flex items-center gap-1 text-[11px] text-slate-400">
          <svg className="w-3.5 h-3.5" fill="none" viewBox="0 0 24 24" strokeWidth="2" stroke="currentColor" aria-hidden="true">
            <path strokeLinecap="round" strokeLinejoin="round" d="M16.5 10.5V6.75a4.5 4.5 0 10-9 0v3.75m-.75 11.25h10.5a2.25 2.25 0 002.25-2.25v-6.75a2.25 2.25 0 00-2.25-2.25H6.75a2.25 2.25 0 00-2.25 2.25v6.75a2.25 2.25 0 002.25 2.25z" />
          </svg>
          변경 불가
        </span>
      </div>
      <p id="cr-recipient-hint" className="text-[11px] text-slate-400 mt-1">
        {isHq ? '배송 이상·상품 정보 오류는 본사가 처리합니다.' : '매장 안 일은 우리 매장 점주가 처리합니다.'} 요청 종류에 따라 정해집니다.
      </p>
    </div>
  );
}
