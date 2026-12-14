import client, { unwrap } from './apiClient';

/** 카드 충전 주문 만들기 — 결제창을 열 때 쓸 주문번호·금액·공개 키를 받는다 */
export function prepareCardCharge(amount, changeRequestId = null) {
  return unwrap(client.post('/owner/card-charges', { amount, changeRequestId }));
}

/** 결제창에서 돌아온 결제 승인 + 예치금 반영. 실패는 결과 화면이 직접 보여 주므로 토스트를 띄우지 않는다 */
export function confirmCardCharge({ paymentKey, orderId, amount }) {
  return unwrap(client.post('/owner/card-charges/confirm', { paymentKey, orderId, amount }, { silent: true }));
}

/** 결제창에서 취소·실패로 돌아왔을 때 주문을 실패로 남긴다 */
export function failCardCharge(orderId, code, message) {
  return unwrap(client.post(`/owner/card-charges/${encodeURIComponent(orderId)}/fail`, { code, message }, { silent: true }));
}

export function getCardCharge(orderId) {
  return unwrap(client.get(`/owner/card-charges/${encodeURIComponent(orderId)}`, { silent: true }));
}

/** 우리 매장의 카드 충전 내역(최근 50건)과 각각의 취소 요청 */
export function getOwnerCardCharges() {
  return unwrap(client.get('/owner/card-charges', { errorContext: '카드 충전 내역을 불러오지 못했습니다.' }));
}

/** 카드 충전 취소 요청 — 본사가 승인하면 예치금에서 빼고 원래 카드 결제를 그 금액만큼 취소한다 */
export function requestCardCancel(orderId, { amount, reason }) {
  return unwrap(client.post(`/owner/card-charges/${encodeURIComponent(orderId)}/cancel-requests`, { amount, reason }));
}

/** 본사 승인 전에 취소 요청을 거둔다 */
export function withdrawCardCancel(cancelId) {
  return unwrap(client.post(`/owner/card-charges/cancel-requests/${cancelId}/withdraw`));
}
