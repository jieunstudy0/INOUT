import { useState } from 'react';
import { changeExpectedDate, completeDelivery, generateWaybill, startShipping } from '../../api/deliveryApi';
import { confirmDialog } from '../../utils/dialog';
import { expectedRange, formatDue } from '../../utils/dueDate';
import { Toast } from '../../utils/toast';

const dateInput = 'block w-full border border-slate-300 rounded-lg bg-white text-slate-800 focus:outline-none focus:ring-2 focus:ring-indigo-500/30';

/**
 * 배송 준비 상태의 운송장·도착 예정일 입력 → 발송 (본사 배송 관리 목록·상세 공통).
 * 운송장을 발급한 뒤에도 발송하기 전까지는 계속 보여야 한다 (예전에는 번호가 생기면 목록에서 [발송] 버튼이 사라졌다).
 */
export function WaybillForm({ deliveryId, orderId, trackingNumber, onChanged, wide = false }) {
  const [value, setValue] = useState(trackingNumber || '');
  const range = expectedRange();
  const [expected, setExpected] = useState(range.initial);
  const [busy, setBusy] = useState('');

  const generate = async () => {
    setBusy('issue');
    try {
      const detail = await generateWaybill(deliveryId);
      setValue(detail?.trackingNumber || '');
      Toast.success('CJ대한통운 운송장이 발급되었습니다.');
      onChanged();
    } catch {
      /* 실패 안내는 인터셉터가 띄운다 */
    } finally {
      setBusy('');
    }
  };

  const submit = async (e) => {
    e.preventDefault();
    const number = value.trim();
    if (!number) return Toast.warning('운송장 번호를 입력해 주세요.');
    if (!expected) return Toast.warning('도착 예정일을 골라 주세요.');
    if (!await confirmDialog('이 운송장으로 발송을 시작할까요?', {
      title: '발송 시작 확인',
      subtitle: `발주 #${orderId}`,
      details: [{ label: '운송장 번호', value: number }, { label: '도착 예정일', value: formatDue(expected) }],
      notes: ['매장에 도착 예정일이 알림으로 갑니다.', '발송을 시작하면 매장에서 배송 조회를 할 수 있고, 배송 준비로 되돌릴 수 없습니다.'],
      confirmLabel: '발송 시작',
      danger: false,
    })) return undefined;
    setBusy('ship');
    try {
      await startShipping(orderId, number, expected);
      Toast.success('배송이 시작되었습니다.');
      onChanged();
    } catch {
      /* 실패 안내는 인터셉터가 띄운다 */
    } finally {
      setBusy('');
    }
    return undefined;
  };

  return (
    <form onSubmit={submit} className={wide ? 'space-y-2' : 'w-36 space-y-1.5'}>
      <input type="text" value={value} onChange={(e) => setValue(e.target.value)} placeholder="운송장 번호" aria-label={`발주 #${orderId} 운송장 번호`}
        className={`w-full ${wide ? 'py-2.5 px-3 text-sm' : 'py-1.5 px-2.5 text-xs'} border border-slate-300 rounded-lg bg-white font-mono focus:outline-none focus:ring-2 focus:ring-indigo-500/30`} />
      <label className={`block text-slate-600 ${wide ? 'text-sm' : 'text-xs'}`}>
        도착 예정일
        <input type="date" required value={expected} min={range.min} max={range.max} onChange={(e) => setExpected(e.target.value)}
          className={`${dateInput} mt-1 ${wide ? 'py-2.5 px-3 text-sm' : 'py-1.5 px-2.5 text-xs'}`} />
      </label>
      <div className="grid grid-cols-2 gap-1.5">
        <button type="button" onClick={generate} disabled={!!busy} title="택배사 연동 Mock 자동발급"
          className={`${wide ? 'py-2.5 text-sm' : 'px-2.5 py-1.5 text-xs'} font-semibold rounded-lg bg-amber-50 text-amber-800 border border-amber-200 hover:bg-amber-100 disabled:opacity-50 whitespace-nowrap`}>
          {busy === 'issue' ? '발급 중…' : '자동발급'}
        </button>
        <button type="submit" disabled={!!busy}
          className={`${wide ? 'py-2.5 text-sm' : 'px-2.5 py-1.5 text-xs'} font-semibold rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50 whitespace-nowrap`}>
          {busy === 'ship' ? '처리 중…' : '발송'}
        </button>
      </div>
    </form>
  );
}

/** 배송 중인 배송의 도착 예정일 바꾸기 (늦어지거나 잘못 적었을 때) */
export function ExpectedDateForm({ orderId, expectedDate, onChanged }) {
  const range = expectedRange();
  const [value, setValue] = useState(expectedDate || range.initial);
  const [busy, setBusy] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    setBusy(true);
    try {
      await changeExpectedDate(orderId, value);
      Toast.success('도착 예정일을 바꿨습니다. 매장에 알림이 갑니다.');
      onChanged();
    } catch {
      /* 실패 안내는 인터셉터가 띄운다 */
    } finally {
      setBusy(false);
    }
  };

  return (
    <form onSubmit={submit} className="flex items-end gap-2">
      <label className="min-w-0 flex-1 text-sm text-slate-600">
        도착 예정일
        <input type="date" required value={value} min={range.min} max={range.max} onChange={(e) => setValue(e.target.value)}
          className={`${dateInput} mt-1 py-2.5 px-3 text-sm`} />
      </label>
      <button type="submit" disabled={busy || value === expectedDate}
        className="shrink-0 px-4 py-2.5 text-sm font-semibold rounded-lg border border-slate-300 text-slate-700 hover:bg-slate-50 disabled:opacity-50">
        {busy ? '바꾸는 중…' : '변경'}
      </button>
    </form>
  );
}

/** 배송 중 → 배송 완료 */
export function CompleteDeliveryButton({ orderId, onChanged, className }) {
  const [busy, setBusy] = useState(false);

  const complete = async () => {
    if (!await confirmDialog('이 배송을 완료 처리할까요?', {
      title: '배송 완료 확인',
      subtitle: `발주 #${orderId}`,
      notes: ['완료 처리하면 배송 중으로 되돌릴 수 없습니다.', '매장의 수령 확인은 따로 받습니다.'],
      confirmLabel: '배송 완료',
      danger: false,
    })) return;
    setBusy(true);
    try {
      await completeDelivery(orderId);
      Toast.success('배송 완료 처리되었습니다.');
      onChanged();
    } catch {
      /* 실패 안내는 인터셉터가 띄운다 */
    } finally {
      setBusy(false);
    }
  };

  return (
    <button type="button" onClick={complete} disabled={busy} className={className}>
      {busy ? '처리 중…' : '배송 완료'}
    </button>
  );
}
