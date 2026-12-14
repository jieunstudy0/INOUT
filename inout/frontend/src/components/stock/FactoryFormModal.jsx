import { useState } from 'react';
import { createVendor, updateFactory } from '../../api/stockApi';
import { toFieldErrors } from '../../api/apiClient';
import { Toast } from '../../utils/toast';
import ModalFrame, { ModalButtons, ModalNotes } from '../common/ModalFrame';

const inputCls = 'mt-1 w-full px-3 py-2.5 text-sm border border-slate-300 rounded-xl bg-white focus:outline-none focus:ring-2 focus:ring-indigo-500/30';

/**
 * 자체 공장 등록·수정 — 이름·연락처·생산 기간(만들어 본사 창고까지 보내는 데 걸리는 날).
 * factory를 주면 수정, 없으면 등록. onSaved에는 등록한 공장(수정이면 고친 값)을 넘긴다.
 * 상품 상세의 [+ 공장 등록]과 [상품·재고 › 공장]이 같이 쓴다.
 */
export default function FactoryFormModal({ factory, onClose, onSaved }) {
  const editing = !!factory;
  const [form, setForm] = useState({
    name: factory?.name || '', phone: factory?.phone || '', leadTimeDays: String(factory?.leadTimeDays ?? 3),
  });
  const [errors, setErrors] = useState({});
  const [busy, setBusy] = useState(false);
  const set = (key) => (e) => setForm((f) => ({ ...f, [key]: e.target.value }));

  const submit = async () => {
    const days = Number(form.leadTimeDays);
    const next = {};
    if (!form.name.trim()) next.name = '공장 이름을 입력해 주세요.';
    if (!Number.isInteger(days) || days < 1 || days > 90) next.leadTimeDays = '생산 기간은 1~90일로 입력해 주세요.';
    setErrors(next);
    if (Object.keys(next).length) return;
    const body = { name: form.name.trim(), phone: form.phone.trim() || null, leadTimeDays: days };
    setBusy(true);
    try {
      const saved = editing
        ? (await updateFactory(factory.vendorId, body), { ...factory, ...body })
        : await createVendor({ ...body, type: 'FACTORY' });
      Toast.success(editing ? '공장 정보를 수정했습니다.' : `'${body.name}'을(를) 생산 공장으로 등록했습니다.`);
      onSaved(saved);
    } catch (err) {
      setErrors(toFieldErrors(err?.errors));
    } finally {
      setBusy(false);
    }
  };

  const field = (key, label, props) => (
    <label className="block">
      <span className="text-xs font-semibold text-slate-600">{label}</span>
      <input value={form[key]} onChange={set(key)} className={inputCls} {...props} />
      {errors[key] && <span className="block mt-1 text-xs text-rose-600">{errors[key]}</span>}
    </label>
  );

  return (
    <ModalFrame title={editing ? '공장 정보 수정' : '자체 공장 등록'}
      subtitle="본사가 직접 운영하는 공장 — 생산 요청을 받아 만들어 본사 창고로 보냅니다"
      onClose={onClose} busy={busy}
      footer={<ModalButtons onCancel={onClose} onConfirm={submit} busy={busy} confirmLabel={editing ? '저장' : '공장 등록'} />}>
      <div className="space-y-3">
        {field('name', '공장 이름', { maxLength: 60, placeholder: '예: 인아웃 인천 공장' })}
        {field('phone', '연락처 (선택)', { maxLength: 30, placeholder: '예: 032-710-0300' })}
        {field('leadTimeDays', '생산 기간 (일)', { type: 'number', min: 1, max: 90 })}
      </div>
      <ModalNotes notes={[
        '생산 기간은 생산 요청을 받은 날부터 본사 창고에 들어오기까지 걸리는 날입니다.',
        ...(editing ? ['생산 기간을 바꾸면 희망 입고일을 정하지 않은 진행 중 요청의 예상 입고일도 바뀝니다.'] : []),
      ]} />
    </ModalFrame>
  );
}
