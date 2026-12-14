import client, { unwrap } from './apiClient';

export function getOwnerOrders(params = {}) {
  return unwrap(client.get('/owner/orders', { errorContext: '발주 목록을 불러오지 못했습니다.', params }));
}

export function getOwnerOrderDetail(orderId) {
  return unwrap(client.get(`/owner/orders/${orderId}`, { errorContext: '발주 상세를 불러오지 못했습니다.' }));
}

export function createOwnerOrder(body) {
  return unwrap(client.post('/owner/orders', body));
}

/** 직원 기안을 결제하고 본사에 승인 요청. body: { items: [{ itemId, quantity }], deliveryDueDate(없으면 null) } */
export function modifyAndApproveOwnerOrder(orderId, body) {
  return unwrap(client.patch(`/owner/orders/${orderId}/modify-and-approve`, body));
}

/** 직원 기안 반려. body: { reason } (필수) */
export function rejectOwnerDraft(orderId, body) {
  return unwrap(client.patch(`/owner/orders/${orderId}/reject`, body));
}
