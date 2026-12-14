import client, { unwrap } from './apiClient';

/** 우리 매장 발주 전체. mine이면 내가 올린 발주만. 배송이 있으면 deliveryStatus가 함께 온다 */
export function getEmpOrders({ mine = false, page = 0, size = 10 } = {}) {
  return unwrap(client.get('/emp/orders', { errorContext: '발주 목록을 불러오지 못했습니다.', params: { mine, page, size } }));
}

export function getEmpOrderDetail(orderId) {
  return unwrap(client.get(`/emp/orders/${orderId}`, { errorContext: '발주 상세를 불러오지 못했습니다.' }));
}

export function cancelEmpOrder(orderId) {
  return unwrap(client.patch(`/emp/orders/${orderId}/cancel`));
}

export function getMyOrderHistory() {
  return unwrap(client.get('/emp/orders', { errorContext: '발주 목록을 불러오지 못했습니다.' }));
}
