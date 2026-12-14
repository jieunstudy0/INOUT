/** 본사 입고 요청의 단계 표시 (서버 InboundStage와 같은 값) */
export const INBOUND_STAGE = {
  DRAFT: { label: 'AI 초안 검토', cls: 'bg-teal-50 text-teal-700 border-teal-200' },
  REQUESTED: { label: '수락 대기', cls: 'bg-amber-50 text-amber-800 border-amber-200' },
  ACCEPTED: { label: '입고 예정', cls: 'bg-blue-50 text-blue-700 border-blue-200' },
  COMPLETED: { label: '입고 완료', cls: 'bg-emerald-50 text-emerald-700 border-emerald-200' },
  CLOSED: { label: '취소 · 거절', cls: 'bg-slate-100 text-slate-600 border-slate-200' },
};

/** 입고 목록의 탭. 받아들여지기 전(요청) → 오는 중(예정) → 들어옴(완료) */
export const INBOUND_TABS = [
  { key: 'request', label: '입고 요청', stages: ['DRAFT', 'REQUESTED'], desc: '작성한 요청서와 AI 초안. 공장·협력사가 받아들이면 입고 예정으로 넘어갑니다.' },
  { key: 'expected', label: '입고 예정', stages: ['ACCEPTED'], desc: '공장·협력사가 받아들인 요청. 물건이 도착하면 입고 검수를 합니다.' },
  { key: 'completed', label: '입고 완료', stages: ['COMPLETED'], desc: '본사 창고에 들어와 재고가 늘어난 요청입니다.' },
  { key: 'closed', label: '취소 · 거절', stages: ['CLOSED'], desc: '본사가 반려했거나 공장·협력사가 거절해 닫힌 요청입니다.' },
];

/** 아직 들어오지 않은 수량 (여러 번 나눠 받을 수 있다) */
export const remainingOf = (i) => Math.max(0, (i.quantity ?? 0) - (i.receivedQuantity ?? 0));
