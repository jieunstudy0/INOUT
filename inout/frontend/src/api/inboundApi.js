import client, { unwrap } from './apiClient';

/** 본사 입고 요청 목록. stages: DRAFT·REQUESTED·ACCEPTED·COMPLETED·CLOSED 중 여러 개, keyword: 요청번호·품목·공장/협력사·작성자 (건수도 찾은 것만) → { counts: {단계: 건수}, rows } */
export function getInboundList(stages, keyword) {
  return unwrap(client.get('/admin/inbound', { errorContext: '입고 요청 목록을 불러오지 못했습니다.', params: { stage: stages.join(','), keyword: keyword || undefined } }));
}

export function getInboundDetail(id) {
  return unwrap(client.get(`/admin/inbound/${id}`, { errorContext: '입고 요청을 불러오지 못했습니다.' }));
}

/** 협력사가 받아들였다 → 입고 예정. 본사 창고로 오는 배송이 시작된다 */
export function acceptInbound(id) {
  return unwrap(client.post(`/admin/inbound/${id}/accept`));
}

/** 협력사가 거절했거나 본사가 거둬들인다 → 닫힘 (수락하기 전에만) */
export function declineInbound(id, reason) {
  return unwrap(client.post(`/admin/inbound/${id}/decline`, { reason }));
}
