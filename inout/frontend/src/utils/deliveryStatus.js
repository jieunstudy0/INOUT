/** 배송 상태 표시 (본사 배송 관리, 점주·직원 배송 조회가 같이 쓴다) */
export const DELIVERY_STATUS = {
  READY: { label: '배송 준비', dot: 'bg-amber-400', cls: 'bg-amber-50 text-amber-700 border-amber-200' },
  SHIPPING: { label: '배송 중', dot: 'bg-blue-500', cls: 'bg-blue-50 text-blue-700 border-blue-200' },
  COMPLETED: { label: '배송 완료', dot: 'bg-emerald-500', cls: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
};

/**
 * 매장의 수령 상태. 지금 받을 수 있는지(receiptPending)는 서버가 정하고, 여기서는 이유와 문구만 고른다.
 * label: 목록의 짧은 글 · action: 버튼 글 · guide: 상세의 안내
 */
export function receiptStateOf(d) {
  if (d.receiptPending && d.receivedAt) {
    return { label: '보충분 수령 전', action: '보충분 수령 확인', cls: 'font-semibold text-sky-700', guide: '본사가 부족분을 보충 발송했습니다. 도착하면 받은 수량을 확인해 주세요.' };
  }
  if (d.receiptPending) {
    return { label: '수령 전', action: '수령 확인하기', cls: 'font-semibold text-indigo-700', guide: '물건이 도착하면 실제로 받은 수량을 확인해 주세요. 받은 만큼 매장 재고가 늘어납니다.' };
  }
  if (d.receivedAt) return { label: '수령 완료', cls: 'font-semibold text-emerald-700', guide: '이미 수령 확인한 배송입니다.' };
  if (d.status === 'READY') return { label: '출발 전', cls: 'text-slate-500', guide: '아직 본사에서 출발하지 않았습니다. 발송하면 수령 확인할 수 있습니다.' };
  return { label: '기간 지남', cls: 'text-slate-500', guide: '배송 완료 후 14일이 지나 수령 확인을 받지 않습니다.' };
}
