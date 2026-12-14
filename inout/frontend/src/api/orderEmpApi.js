import client, { unwrap } from './apiClient';

/** 우리 매장 발주 전체. mine이면 내가 올린 발주만. 배송이 있으면 deliveryStatus가 함께 온다 */
export function getEmpOrders({ mine = false, page = 0, size = 10 } = {}) {
  return unwrap(client.get('/emp/orders', { errorContext: '발주 목록을 불러오지 못했습니다.', params: { mine, page, size } }));
}

export function getEmpOrderDetail(orderId) {
  return unwrap(client.get(`/emp/orders/${orderId}`, { errorContext: '발주 상세를 불러오지 못했습니다.' }));
}

/** 기안하기 전 확인. overlaps: 같은 매장 사람이 이미 보낸 발주와 겹치는 것 [{ orderId, requesterName, byOwner, requestDate, status, sameOrder, lines }] */
export function previewEmpOrder(cartDetailIds) {
  return unwrap(client.post('/emp/orders/preview', { cartDetailIds }, { errorContext: '발주 내용을 확인하지 못했습니다.' }));
}

/** confirmedOverlapOrderIds: 겹친다는 안내를 보고도 그대로 신청하기로 한 발주 번호. 새로 겹치면 오류 알림 대신 화면이 안내 창을 띄운다 */
export function submitEmpOrder({ cartDetailIds, deliveryDueDate, confirmedOverlapOrderIds }) {
  return unwrap(client.post('/emp/orders', { cartDetailIds, deliveryDueDate, confirmedOverlapOrderIds },
    { handledCodes: ['DUPLICATE_ORDER_DRAFT'] }));
}

export function cancelEmpOrder(orderId) {
  return unwrap(client.patch(`/emp/orders/${orderId}/cancel`));
}