import client, { unwrap } from './apiClient';

// 전체 예치금 내역 및 요약 정보 조회
export function getAdminDepositList(params) {
  return unwrap(client.get('/admin/deposits', { errorContext: '예치금 내역을 불러오지 못했습니다.', params }));
}

// 관리자 수동 충전 API (본사 직접 지급)
export function adminChargeDeposit(data) {
  return unwrap(client.post('/admin/deposits/charge', data));
}

// 셀렉트 박스용 가맹점 목록 조회 API
export function getFranchiseeUserList() {
  return unwrap(client.get('/admin/deposits/franchisees', { errorContext: '가맹점 목록을 불러오지 못했습니다.' }));
}

/** 승인 대기 중인 충전 신청 목록 (OWNER 신청분) */
export function getPendingChargeRequests() {
  return unwrap(client.get('/admin/charges/pending', { errorContext: '충전 요청 목록을 불러오지 못했습니다.' }));
}

/** 충전 신청 상세: { charge, currentBalance, maxApprovedAmount, recentCharges } */
export function getChargeDetail(chargeId) {
  return unwrap(client.get(`/admin/charges/${chargeId}`, { errorContext: '충전 신청을 불러오지 못했습니다.' }));
}

/**
 * 충전 신청 승인 → 매장 예치금 반영.
 * body: { approvedAmount, adjustReason } — 신청 금액과 다르게 승인(조건부 승인)하면 adjustReason이 필요하다
 */
export function approveChargeRequest(chargeId, body) {
  return unwrap(client.patch(`/admin/charges/${chargeId}/approve`, body || {}));
}

/** 충전 신청 반려 */
export function rejectChargeRequest(chargeId, reason) {
  return unwrap(client.patch(`/admin/charges/${chargeId}/reject`, { reason: reason || '본사 검토 후 반려' }));
}

/** 카드 충전 취소 요청 목록. status를 비우면 전부 → { requestedCount, cancellingCount, items(페이지) } */
export function getCardCancels(params) {
  return unwrap(client.get('/admin/card-cancels', { errorContext: '카드 충전 취소 요청을 불러오지 못했습니다.', params }));
}

/** 취소 요청 상세: 요청·원래 결제·예치금 차감/되돌림·결제사 취소 시도·같은 결제의 다른 요청 */
export function getCardCancelDetail(cancelId) {
  return unwrap(client.get(`/admin/card-cancels/${cancelId}`, { errorContext: '카드 충전 취소 요청을 불러오지 못했습니다.' }));
}

/** 승인: 매장 예치금에서 빼고 카드 결제를 그 금액만큼 취소한다 */
export function approveCardCancel(cancelId) {
  return unwrap(client.post(`/admin/card-cancels/${cancelId}/approve`));
}

export function rejectCardCancel(cancelId, reason) {
  return unwrap(client.post(`/admin/card-cancels/${cancelId}/reject`, { reason }));
}

/** 예치금 거래 한 건의 상세: 금액·잔액과 그 돈이 생긴 충전 신청·카드 결제·카드 취소·발주·배송 신고 */
export function getAdminDepositHistoryDetail(historyId) {
  return unwrap(client.get(`/admin/deposits/${historyId}`, { errorContext: '예치금 거래를 불러오지 못했습니다.' }));
}
