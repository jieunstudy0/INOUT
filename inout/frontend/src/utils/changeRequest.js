/**
 * 수정 요청 종류. handler: 처리하는 쪽 (OWNER = 소속 매장 점주, HQ = 본사) — 서버 ChangeRequestCategory와 같다.
 * target: 점주가 요청 상세에서 바로 고칠 대상을 고르는 칸. template: 내용 칸에 미리 넣는 안내
 */
export const REQUEST_CATEGORIES = [
  { value: 'DELIVERY_ISSUE', label: '배송 이상 (수량 부족·파손·오배송·기타)', handler: 'HQ' },
  { value: 'ITEM_INFO', label: '본사 상품 정보 오류', handler: 'HQ' },
  {
    value: 'STOCK_CORRECTION', label: '매장 재고 정정', handler: 'OWNER', template: '실제 수량: \n이유: ',
    target: { refType: 'STORE_STOCK', label: '어느 상품인가요?', ask: '어느 상품인지 골라 주세요.', title: '수량 정정', empty: '매장 재고에 등록된 상품이 없습니다. 내용에 적어 주세요.' },
  },
  {
    value: 'ORDER_CHANGE', label: '발주 수정·취소', handler: 'OWNER', template: '바꿀 내용(품목·수량 또는 취소): \n이유: ',
    target: {
      refType: 'ORDER', label: '어느 발주인가요?', ask: '어느 발주인지 골라 주세요.', title: '수정·취소', empty: '내가 올린 발주 중 고칠 수 있는 것이 없습니다.',
      hint: '내가 올린 발주 중 본사가 처리하기 전인 것만 나옵니다. 본사가 승인한 발주는 고칠 수 없습니다.',
    },
  },
  {
    value: 'LEAVE_CHANGE', label: '연차 변경·취소', handler: 'OWNER', template: '바꿀 날짜 또는 취소: \n이유: ',
    target: { refType: 'LEAVE', label: '어느 연차인가요?', ask: '어느 연차인지 골라 주세요.', title: '변경·취소', empty: '신청했거나 승인된 연차가 없습니다.' },
  },
  { value: 'PROFILE_CHANGE', label: '내 정보 수정', handler: 'OWNER', template: '바꿀 이름·연락처·입사일: ' },
  { value: 'OTHER', label: '기타 매장 요청', handler: 'OWNER' },
];

/**
 * 배송 이상의 세부 종류 — 서버 DeliveryIssueType과 같다.
 * template: 내용 칸에 미리 넣어 두는 안내 (무엇을 적으면 본사가 바로 처리할 수 있는지)
 */
export const DELIVERY_ISSUE_TYPES = [
  { value: 'SHORTAGE', label: '수량 부족', hint: '발주보다 덜 왔어요', template: '상황: ' },
  { value: 'DAMAGED', label: '파손', hint: '깨지거나 상했어요', template: '상태: ' },
  { value: 'WRONG_ITEM', label: '오배송', hint: '다른 상품이 왔어요', template: '상황: ' },
  { value: 'OTHER', label: '기타', hint: '포장·유통기한·지연 등', template: '상황: ' },
];

/** 매장의 수정 요청 목록을 나누는 단계 — 서버 RequestStep과 같다. 마지막으로 끝낸 일로 나눈다. hint: 그 단계에서 무엇을 기다리는지 */
export const REQUEST_STEPS = [
  { key: 'REQUESTED', label: '요청 접수', hint: '보낸 요청입니다. 수량 부족·파손·오배송은 매장이 수령 확인을 하면 다음 단계로 넘어갑니다.' },
  { key: 'RECEIVED', label: '수령 확인', hint: '매장이 수령 확인을 마쳤습니다. 본사가 수량을 확인할 차례입니다.' },
  { key: 'COUNTED', label: '본사 수량 확인', hint: '본사가 수량을 확인했습니다. 다시 보내기·환불·돌려받기가 남았습니다.' },
  { key: 'FINISHED', label: '처리 완료', hint: '처리가 끝난 요청입니다. 반려하거나 취소한 요청도 여기 있습니다.' },
];

/** 점주에게 보낸 요청은 수령·수량 확인이 없어 두 단계뿐이다 */
export const OWNER_REQUEST_STEPS = [
  { key: 'REQUESTED', label: '요청 접수', hint: '점주가 아직 처리를 끝내지 않은 요청입니다.' },
  { key: 'FINISHED', label: '처리 완료', hint: '처리가 끝난 요청입니다. 반려하거나 취소한 요청도 여기 있습니다.' },
];

export const REQUEST_STATUS_META = {
  REQUESTED: { label: '접수', cls: 'bg-sky-50 text-sky-700 border-sky-200' },
  IN_PROGRESS: { label: '처리 중', cls: 'bg-amber-50 text-amber-700 border-amber-200' },
  DONE: { label: '완료', cls: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  REJECTED: { label: '반려', cls: 'bg-rose-50 text-rose-700 border-rose-200' },
  CANCELLED: { label: '취소', cls: 'bg-slate-50 text-slate-500 border-slate-200' },
};

/** 예치금 충전 요청 상태 — 직원 입장에서 어디까지 왔는지 */
export const DEPOSIT_REQUEST_STATUS = {
  REQUESTED: { label: '점주 확인 중', cls: 'bg-slate-100 text-slate-700' },
  IN_PROGRESS: { label: '본사 승인 대기', cls: 'bg-indigo-50 text-indigo-700 border border-indigo-200' },
  DONE: { label: '충전 완료', cls: 'bg-indigo-600 text-white' },
  REJECTED: { label: '반려', cls: 'bg-slate-200 text-slate-700' },
  CANCELLED: { label: '요청 취소', cls: 'bg-white text-slate-400 border border-slate-200' },
};

/** 점주가 요청 상세에서 바로 고칠 수 있는 요청인지 (서버 OwnerResolveService와 같다. 화면은 OwnerTaskPanel) */
const OWNER_TASKS = ['STOCK_CORRECTION', 'ORDER_CHANGE', 'LEAVE_CHANGE', 'PROFILE_CHANGE'];
export const hasOwnerTask = (request) => request.canHandle && OWNER_TASKS.includes(request.category);

/** role: 'emp' | 'owner' — 점주는 본사에 보내는 종류만 고를 수 있다. */
export function categoriesFor(role) {
  return role === 'owner' ? REQUEST_CATEGORIES.filter((c) => c.handler === 'HQ') : REQUEST_CATEGORIES;
}
