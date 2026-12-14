/** 점주·직원이 보는 발주 상태 */
const STORE_ORDER_STATUS = {
  REQUESTED: { label: '기안 승인 대기', cls: 'bg-amber-100 text-amber-800' },
  ORDERED: { label: '본사 승인 대기', cls: 'bg-blue-100 text-blue-700' },
  PAID: { label: '본사 승인 대기', cls: 'bg-blue-100 text-blue-700' },
  APPROVED: { label: '본사 승인 완료', cls: 'bg-emerald-100 text-emerald-700' },
  COMPLETED: { label: '본사 승인 완료', cls: 'bg-emerald-100 text-emerald-700' },
  PARTIAL: { label: '부분 처리', cls: 'bg-amber-100 text-amber-700' },
  REJECTED: { label: '반려', cls: 'bg-rose-100 text-rose-700' },
  CANCELLED: { label: '취소', cls: 'bg-slate-100 text-slate-500' },
};

/** 직원에게 '기안 승인 대기'는 점주의 승인을 기다리는 것이라 그렇게 적는다 */
export function storeOrderStatus(status, role) {
  const meta = STORE_ORDER_STATUS[status] || { label: status || '-', cls: 'bg-slate-100 text-slate-600' };
  return role === 'emp' && status === 'REQUESTED' ? { ...meta, label: '점주 승인 대기' } : meta;
}

/** 아직 정해지지 않은 발주인가 — 이때만 배송 요청 기한의 남은 날을 센다 (보낸 뒤에는 배송 화면에서 센다) */
export const isOrderOpen = (status) => ['REQUESTED', 'ORDERED', 'PAID', 'PARTIAL'].includes(status);
